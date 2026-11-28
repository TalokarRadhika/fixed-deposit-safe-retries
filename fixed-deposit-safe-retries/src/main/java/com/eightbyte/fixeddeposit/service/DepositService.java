package com.eightbyte.fixeddeposit.service;

import com.eightbyte.fixeddeposit.connector.BankConnector;
import com.eightbyte.fixeddeposit.connector.dto.BankCreateFdRequest;
import com.eightbyte.fixeddeposit.connector.dto.BankTransactionResponse;
import com.eightbyte.fixeddeposit.dto.CreateDepositRequest;
import com.eightbyte.fixeddeposit.dto.DepositResponse;
import com.eightbyte.fixeddeposit.dto.DepositStatus;
import com.eightbyte.fixeddeposit.exception.BankDuplicateTransactionException;
import com.eightbyte.fixeddeposit.exception.BankTimeoutException;
import com.eightbyte.fixeddeposit.exception.BankUnavailableException;
import com.eightbyte.fixeddeposit.exception.DepositNotFoundException;
import com.eightbyte.fixeddeposit.util.AccountMasker;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * The business flow. It keeps no state at all: the bank's records are the only source of truth.
 */
@Service
public class DepositService {

    private final BankConnector bankConnector;
    private final TransactionReferenceGenerator referenceGenerator;

    public DepositService(BankConnector bankConnector, TransactionReferenceGenerator referenceGenerator) {
        this.bankConnector = bankConnector;
        this.referenceGenerator = referenceGenerator;
    }

    /**
     * Safe create:
     * 1. same client + key always gives the same transactionRef
     * 2. ask the bank about that ref FIRST. Found: return it, do not create
     * 3. not found: call create exactly once
     * 4. create timed out: the outcome is unknown, answer PENDING (the caller retries, step 2 finds it)
     */
    public DepositResponse createDeposit(String clientId, String idempotencyKey, CreateDepositRequest request) {
        String transactionRef = referenceGenerator.generate(clientId, idempotencyKey);
        String maskedAccount = AccountMasker.mask(request.sourceAccount());
        try {
            Optional<BankTransactionResponse> existing = bankConnector.findTransaction(transactionRef);
            if (existing.isPresent()) {
                return toResponse(transactionRef, existing.get(), maskedAccount);
            }
            return openNewDeposit(transactionRef, request, maskedAccount);
        } catch (BankUnavailableException e) {
            throw e.withTransactionRef(transactionRef);
        }
    }

    /** Looks a transaction up at the bank. The bank's reply has no account number, so none is returned. */
    public DepositResponse getDeposit(String transactionRef) {
        try {
            BankTransactionResponse transaction = bankConnector.findTransaction(transactionRef)
                    .orElseThrow(() -> new DepositNotFoundException(transactionRef));
            return toResponse(transactionRef, transaction, null);
        } catch (BankUnavailableException e) {
            throw e.withTransactionRef(transactionRef);
        }
    }

    private DepositResponse openNewDeposit(String transactionRef, CreateDepositRequest request, String maskedAccount) {
        BankCreateFdRequest bankRequest = new BankCreateFdRequest(
                transactionRef,
                request.customerRef(),
                request.sourceAccount(),
                request.amount().setScale(0, RoundingMode.UNNECESSARY), // validated as a whole number
                request.tenureMonths());
        try {
            return toResponse(transactionRef, bankConnector.createDeposit(bankRequest), maskedAccount);
        } catch (BankTimeoutException e) {
            // The bank may or may not have opened the FD. Do NOT guess: tell the caller to check later.
            return new DepositResponse(transactionRef, DepositStatus.PENDING, null, null, maskedAccount);
        } catch (BankDuplicateTransactionException e) {
            // Someone created it between our status check and our create call: read what the bank has.
            return bankConnector.findTransaction(transactionRef)
                    .map(transaction -> toResponse(transactionRef, transaction, maskedAccount))
                    .orElseThrow(() -> new BankUnavailableException(e));
        }
    }

    private DepositResponse toResponse(String transactionRef, BankTransactionResponse transaction, String maskedAccount) {
        String bankStatus = transaction.status() == null ? "" : transaction.status().toUpperCase(Locale.ROOT);
        return switch (bankStatus) {
            case "SUCCESS" -> new DepositResponse(transactionRef, DepositStatus.SUCCESS,
                    transaction.fdAccountNumber(), null, maskedAccount);
            case "FAILED" -> new DepositResponse(transactionRef, DepositStatus.FAILED,
                    null, transaction.reason(), maskedAccount);
            default -> throw new BankUnavailableException(); // a status we do not understand is not trustworthy
        };
    }
}
