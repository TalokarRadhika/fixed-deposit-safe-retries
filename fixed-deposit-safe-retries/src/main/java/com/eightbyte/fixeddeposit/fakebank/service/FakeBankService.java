package com.eightbyte.fixeddeposit.fakebank.service;

import com.eightbyte.fixeddeposit.fakebank.config.FakeBankProperties;
import com.eightbyte.fixeddeposit.fakebank.dto.FakeBankCreateRequest;
import com.eightbyte.fixeddeposit.fakebank.dto.FakeBankTransactionResponse;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

/**
 * Pretends to be the bank. It remembers every transaction it processed, in memory.
 * Nothing in the deposit service package calls this class: it is reached over HTTP only.
 */
@Service
public class FakeBankService {

    private static final BigDecimal INSUFFICIENT_FUNDS_AMOUNT = BigDecimal.valueOf(13);
    private static final BigDecimal BANK_DOWN_AMOUNT = BigDecimal.valueOf(500);
    private static final BigDecimal SLOW_AMOUNT = BigDecimal.valueOf(999);
    private static final long FIRST_FD_NUMBER = 9_000_001_234L;

    private final FakeBankProperties properties;
    private final ConcurrentMap<String, FakeBankTransactionResponse> transactions = new ConcurrentHashMap<>();
    private final AtomicLong fdSequence = new AtomicLong(FIRST_FD_NUMBER);
    private final AtomicInteger createCalls = new AtomicInteger();
    private final AtomicInteger statusCalls = new AtomicInteger();

    public FakeBankService(FakeBankProperties properties) {
        this.properties = properties;
    }

    public FakeBankTransactionResponse createFd(FakeBankCreateRequest request) {
        createCalls.incrementAndGet();
        String transactionRef = request.transactionRef();

        if (transactions.containsKey(transactionRef)) {
            throw new FakeBankDuplicateTransactionException();
        }
        if (isAmount(request, BANK_DOWN_AMOUNT)) {
            throw new FakeBankUnavailableException(); // nothing is recorded
        }
        if (isAmount(request, INSUFFICIENT_FUNDS_AMOUNT)) {
            FakeBankTransactionResponse failed =
                    new FakeBankTransactionResponse(transactionRef, "FAILED", null, "INSUFFICIENT_FUNDS");
            return record(failed);
        }

        FakeBankTransactionResponse success = new FakeBankTransactionResponse(
                transactionRef, "SUCCESS", "FD" + fdSequence.getAndIncrement(), null);
        record(success); // recorded FIRST ...
        if (isAmount(request, SLOW_AMOUNT)) {
            waitBeforeAnswering(); // ... then the answer is delayed: the caller's timeout fires, the FD still exists
        }
        return success;
    }

    public Optional<FakeBankTransactionResponse> findTransaction(String transactionRef) {
        statusCalls.incrementAndGet();
        return Optional.ofNullable(transactions.get(transactionRef));
    }

    // ---- counters and reset: used by tests and demos to see what the "bank" really received ----

    public int getCreateCallCount() {
        return createCalls.get();
    }

    public int getStatusCallCount() {
        return statusCalls.get();
    }

    public int getTransactionCount() {
        return transactions.size();
    }

    public void reset() {
        transactions.clear();
        createCalls.set(0);
        statusCalls.set(0);
        fdSequence.set(FIRST_FD_NUMBER);
    }

    private FakeBankTransactionResponse record(FakeBankTransactionResponse response) {
        if (transactions.putIfAbsent(response.transactionRef(), response) != null) {
            throw new FakeBankDuplicateTransactionException(); // two identical requests raced: only one wins
        }
        return response;
    }

    private static boolean isAmount(FakeBankCreateRequest request, BigDecimal expected) {
        return request.amount().compareTo(expected) == 0;
    }

    private void waitBeforeAnswering() {
        try {
            Thread.sleep(properties.slowResponseDelay().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
