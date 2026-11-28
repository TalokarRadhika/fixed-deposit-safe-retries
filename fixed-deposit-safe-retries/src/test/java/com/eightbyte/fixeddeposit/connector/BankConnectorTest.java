package com.eightbyte.fixeddeposit.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.eightbyte.fixeddeposit.config.BankClientConfig;
import com.eightbyte.fixeddeposit.config.BankProperties;
import com.eightbyte.fixeddeposit.connector.dto.BankCreateFdRequest;
import com.eightbyte.fixeddeposit.connector.dto.BankTransactionResponse;
import com.eightbyte.fixeddeposit.exception.BankCircuitOpenException;
import com.eightbyte.fixeddeposit.exception.BankConnectionException;
import com.eightbyte.fixeddeposit.exception.BankDuplicateTransactionException;
import com.eightbyte.fixeddeposit.exception.BankTimeoutException;
import com.eightbyte.fixeddeposit.exception.BankUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Connector tests with a mocked HTTP server. They use the PRODUCTION circuit breaker and retry
 * configuration (BankClientConfig), so what is tested is what runs.
 * MockRestServiceServer fails the test if more (or fewer) requests arrive than expected,
 * which is how "create is never retried" and "the bank is not called when the circuit is open" are proven.
 */
class BankConnectorTest {

    private static final String BASE_URL = "http://bank.test/fake-bank";
    private static final String STATUS_URL = BASE_URL + "/transactions/FD1";
    private static final String CREATE_URL = BASE_URL + "/fd";
    private static final String SUCCESS_JSON =
            "{\"transactionRef\":\"FD1\",\"status\":\"SUCCESS\",\"fdAccountNumber\":\"FD9000001234\"}";

    private MockRestServiceServer bank;
    private CircuitBreaker circuitBreaker;
    private BankConnector connector;

    @BeforeEach
    void setUp() {
        BankProperties properties = new BankProperties(
                BASE_URL,
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                new BankProperties.CircuitBreakerSettings(5, Duration.ofSeconds(30)),
                new BankProperties.StatusReadRetrySettings(2, Duration.ofMillis(1)));

        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        bank = MockRestServiceServer.bindTo(builder).build();

        BankClientConfig config = new BankClientConfig();
        circuitBreaker = config.bankCircuitBreaker(properties);
        connector = new BankConnector(builder.build(), circuitBreaker, config.statusReadRetry(properties));
    }

    private static BankCreateFdRequest createRequest() {
        return new BankCreateFdRequest("FD1", "CUST-1001", "501234567890", BigDecimal.valueOf(25000), 12);
    }

    // ------------------------------------------------------------ status reads

    @Test
    void foundTransactionIsReturned() {
        bank.expect(ExpectedCount.once(), requestTo(STATUS_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(SUCCESS_JSON, MediaType.APPLICATION_JSON));

        Optional<BankTransactionResponse> result = connector.findTransaction("FD1");

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo("SUCCESS");
        assertThat(result.get().fdAccountNumber()).isEqualTo("FD9000001234");
        bank.verify();
    }

    @Test
    void notFoundIsAnEmptyResultAndDoesNotCountAgainstTheCircuitBreaker() {
        bank.expect(ExpectedCount.times(5), requestTo(STATUS_URL))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"NOT_FOUND\"}"));

        for (int i = 0; i < 5; i++) {
            assertThat(connector.findTransaction("FD1")).isEmpty();
        }

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(circuitBreaker.getMetrics().getNumberOfBufferedCalls()).isZero();
        bank.verify();
    }

    @Test
    void statusReadIsRetriedOnceOnConnectionFailureAndThenFails() {
        bank.expect(ExpectedCount.times(2), requestTo(STATUS_URL))
                .andRespond(withException(new ConnectException("Connection refused")));

        assertThatThrownBy(() -> connector.findTransaction("FD1")).isInstanceOf(BankConnectionException.class);

        bank.verify(); // exactly 2 requests: the first try and one retry
    }

    @Test
    void statusReadRetrySucceedsWhenTheSecondAttemptWorks() {
        bank.expect(ExpectedCount.once(), requestTo(STATUS_URL))
                .andRespond(withException(new ConnectException("Connection refused")));
        bank.expect(ExpectedCount.once(), requestTo(STATUS_URL))
                .andRespond(withSuccess(SUCCESS_JSON, MediaType.APPLICATION_JSON));

        assertThat(connector.findTransaction("FD1")).isPresent();

        bank.verify();
    }

    @Test
    void statusReadTimeoutIsNotRetried() {
        bank.expect(ExpectedCount.once(), requestTo(STATUS_URL))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> connector.findTransaction("FD1")).isInstanceOf(BankTimeoutException.class);

        bank.verify(); // exactly 1 request
    }

    // ------------------------------------------------------------ create

    @Test
    void createSendsTheRequestAndReturnsTheBanksAnswer() {
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.transactionRef").value("FD1"))
                .andExpect(jsonPath("$.amount").value(25000))
                .andRespond(withSuccess(SUCCESS_JSON, MediaType.APPLICATION_JSON));

        BankTransactionResponse response = connector.createDeposit(createRequest());

        assertThat(response.status()).isEqualTo("SUCCESS");
        bank.verify();
    }

    @Test
    void createIsNeverRetriedAfterAConnectionFailure() {
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withException(new ConnectException("Connection refused")));

        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankConnectionException.class);

        bank.verify(); // a retry would be a 2nd request and fail the test
    }

    @Test
    void createIsNeverRetriedAfterAReadTimeoutAndTheOutcomeIsUnknown() {
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankTimeoutException.class);

        bank.verify();
    }

    @Test
    void createIsNeverRetriedAfterA503() {
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankUnavailableException.class);

        bank.verify();
    }

    @Test
    void duplicateAnswerFromTheBankIsReportedAsDuplicate() {
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"DUPLICATE_TRANSACTION\"}"));

        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankDuplicateTransactionException.class);
    }

    // ------------------------------------------------------------ circuit breaker

    @Test
    void circuitOpensAfterFiveFailedCallsAndThenTheBankIsNotCalledAtAll() {
        bank.expect(ExpectedCount.times(5), requestTo(CREATE_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                    .isInstanceOf(BankUnavailableException.class);
        }
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // 6th call (create) and a status read: both are rejected immediately
        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankCircuitOpenException.class);
        assertThatThrownBy(() -> connector.findTransaction("FD1"))
                .isInstanceOf(BankCircuitOpenException.class);

        bank.verify(); // still exactly 5 HTTP requests: the open circuit made none
    }

    @Test
    void aSuccessfulCallInTheWindowKeepsTheCircuitClosed() {
        bank.expect(ExpectedCount.times(4), requestTo(CREATE_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withSuccess(SUCCESS_JSON, MediaType.APPLICATION_JSON));
        bank.expect(ExpectedCount.once(), requestTo(CREATE_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                    .isInstanceOf(BankUnavailableException.class);
        }
        connector.createDeposit(createRequest()); // success breaks the streak
        assertThatThrownBy(() -> connector.createDeposit(createRequest()))
                .isInstanceOf(BankUnavailableException.class);

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        bank.verify();
    }
}
