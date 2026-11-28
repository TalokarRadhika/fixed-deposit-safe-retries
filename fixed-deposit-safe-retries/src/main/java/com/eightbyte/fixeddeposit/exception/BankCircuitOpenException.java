package com.eightbyte.fixeddeposit.exception;

/** The circuit breaker is open: the bank was NOT called. */
public class BankCircuitOpenException extends BankUnavailableException {

    public BankCircuitOpenException(Throwable cause) {
        super(cause);
    }
}
