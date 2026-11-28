package com.eightbyte.fixeddeposit.fakebank.service;

public class FakeBankUnavailableException extends RuntimeException {

    public FakeBankUnavailableException() {
        super("Fake bank is down");
    }
}
