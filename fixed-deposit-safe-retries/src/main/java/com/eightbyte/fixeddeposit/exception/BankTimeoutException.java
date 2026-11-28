package com.eightbyte.fixeddeposit.exception;

/**
 * The bank did not answer in time, or the answer was lost. For a create call the outcome is
 * UNKNOWN (the bank may have opened the FD), so the service answers 202 PENDING instead of an error.
 */
public class BankTimeoutException extends BankUnavailableException {

    public BankTimeoutException(Throwable cause) {
        super(cause);
    }
}
