package com.eightbyte.fixeddeposit.exception;

/**
 * The bank answered 409 DUPLICATE_TRANSACTION. Internal signal only (never shown to callers): the
 * service reacts by reading the existing transaction from the bank.
 */
public class BankDuplicateTransactionException extends RuntimeException {

    public BankDuplicateTransactionException() {
        super("Bank reported a duplicate transaction reference");
    }
}
