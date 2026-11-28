package com.eightbyte.fixeddeposit.fakebank.service;

public class FakeBankDuplicateTransactionException extends RuntimeException {

    public FakeBankDuplicateTransactionException() {
        super("Duplicate transaction reference");
    }
}
