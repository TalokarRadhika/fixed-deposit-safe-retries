package com.eightbyte.fixeddeposit.constants;

/** Machine-readable reason codes returned to callers. */
public final class ReasonCodes {

    public static final String BANK_UNAVAILABLE = "BANK_UNAVAILABLE";
    /** Comes from the bank inside a FAILED deposit result (HTTP 200), not from an error response. */
    public static final String INSUFFICIENT_FUNDS = "INSUFFICIENT_FUNDS";
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private ReasonCodes() {
    }
}
