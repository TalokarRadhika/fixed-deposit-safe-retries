package com.eightbyte.fixeddeposit.connector;

import com.eightbyte.fixeddeposit.connector.dto.BankCreateFdRequest;
import com.eightbyte.fixeddeposit.connector.dto.BankTransactionResponse;
import com.eightbyte.fixeddeposit.exception.BankCircuitOpenException;
import com.eightbyte.fixeddeposit.exception.BankConnectionException;
import com.eightbyte.fixeddeposit.exception.BankDuplicateTransactionException;
import com.eightbyte.fixeddeposit.exception.BankTimeoutException;
import com.eightbyte.fixeddeposit.exception.BankUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * The only class that talks to the bank. It turns HTTP details into Java results and exceptions,
 * guards every call with the circuit breaker and retries status reads (never creates).
 */
@Component
public class BankConnector {

    private final RestClient bankRestClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry statusReadRetry;

    public BankConnector(RestClient bankRestClient, CircuitBreaker bankCircuitBreaker, Retry statusReadRetry) {
        this.bankRestClient = bankRestClient;
        this.circuitBreaker = bankCircuitBreaker;
        this.statusReadRetry = statusReadRetry;
    }

    /**
     * Asks the bank about a transaction. Empty means the bank has no record of it (404).
     * A connection failure is retried once; reads are safe to repeat.
     */
    public Optional<BankTransactionResponse> findTransaction(String transactionRef) {
        // A 404 is a normal answer, not a sign of bank health, so it is "neutral" for the breaker.
        Supplier<Optional<BankTransactionResponse>> guardedRead =
                () -> guarded(() -> fetchStatus(transactionRef), Optional::isEmpty);
        return Retry.decorateSupplier(statusReadRetry, guardedRead).get();
    }

    /**
     * Sends the create request exactly once. There is deliberately NO retry here: this call moves
     * money. Failures are reported to the caller, which decides what to do (see DepositService).
     */
    public BankTransactionResponse createDeposit(BankCreateFdRequest request) {
        return guarded(() -> postCreate(request), result -> false);
    }

    // ------------------------------------------------------------------ HTTP calls

    private Optional<BankTransactionResponse> fetchStatus(String transactionRef) {
        try {
            BankTransactionResponse body = bankRestClient.get()
                    .uri("/transactions/{ref}", transactionRef)
                    .retrieve()
                    .body(BankTransactionResponse.class);
            if (body == null) {
                throw new BankUnavailableException();
            }
            return Optional.of(body);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            throw new BankUnavailableException(e);
        } catch (ResourceAccessException e) {
            // Reading is safe to repeat, so anything that is not a timeout is treated as a connection failure
            throw BankFailureClassifier.isReadTimeout(e)
                    ? new BankTimeoutException(e)
                    : new BankConnectionException(e);
        } catch (RestClientException e) {
            throw new BankUnavailableException(e);
        }
    }

    private BankTransactionResponse postCreate(BankCreateFdRequest request) {
        try {
            BankTransactionResponse body = bankRestClient.post()
                    .uri("/fd")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(BankTransactionResponse.class);
            if (body == null) {
                throw new BankTimeoutException(null); // the bank answered but we cannot tell what happened
            }
            return body;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                throw new BankDuplicateTransactionException();
            }
            throw new BankUnavailableException(e);
        } catch (ResourceAccessException e) {
            // Only a failure to CONNECT proves the bank saw nothing. Anything else (read timeout,
            // connection reset) leaves the outcome unknown, which the service reports as PENDING.
            throw BankFailureClassifier.isConnectFailure(e)
                    ? new BankConnectionException(e)
                    : new BankTimeoutException(e);
        } catch (RestClientException e) {
            throw new BankTimeoutException(e);
        }
    }

    // ------------------------------------------------------------------ circuit breaker

    /**
     * Runs one bank call under the circuit breaker, recording the outcome by hand:
     * - breaker open: BankCircuitOpenException, the bank is not called
     * - BankUnavailableException (503, timeout, connection failure): recorded as a FAILURE
     * - normal result: recorded as a success, unless isNeutral says it should not count at all
     * - duplicate (409): the bank answered correctly, so it counts as a success
     */
    private <T> T guarded(Supplier<T> bankCall, Predicate<T> isNeutral) {
        try {
            circuitBreaker.acquirePermission();
        } catch (CallNotPermittedException e) {
            throw new BankCircuitOpenException(e);
        }
        long startNanos = System.nanoTime();
        try {
            T result = bankCall.get();
            if (isNeutral.test(result)) {
                circuitBreaker.releasePermission();
            } else {
                circuitBreaker.onSuccess(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
            }
            return result;
        } catch (BankUnavailableException e) {
            circuitBreaker.onError(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS, e);
            throw e;
        } catch (BankDuplicateTransactionException e) {
            circuitBreaker.onSuccess(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
            throw e;
        } catch (RuntimeException e) {
            circuitBreaker.releasePermission();
            throw e;
        }
    }
}
