package com.eightbyte.fixeddeposit.logging;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Lets the controller and the exception handler hand the transactionRef and the outcome to the
 * logging filter, which writes the single summary line once the request is finished.
 */
public final class RequestLogContext {

    static final String TRANSACTION_REF = RequestLogContext.class.getName() + ".transactionRef";
    static final String OUTCOME = RequestLogContext.class.getName() + ".outcome";

    private RequestLogContext() {
    }

    public static void record(HttpServletRequest request, String transactionRef, String outcome) {
        if (transactionRef != null) {
            request.setAttribute(TRANSACTION_REF, transactionRef);
        }
        if (outcome != null) {
            request.setAttribute(OUTCOME, outcome);
        }
    }
}
