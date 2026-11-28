package com.eightbyte.fixeddeposit.exception;

/** Could not connect to the bank at all. The only failure for which a status READ is retried once. */
public class BankConnectionException extends BankUnavailableException {

    public BankConnectionException(Throwable cause) {
        super(cause);
    }
}
