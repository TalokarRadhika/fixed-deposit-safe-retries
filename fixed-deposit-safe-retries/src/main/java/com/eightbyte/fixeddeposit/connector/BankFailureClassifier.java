package com.eightbyte.fixeddeposit.connector;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

/**
 * Decides what an I/O failure means by walking the cause chain. Spring wraps the real JDK
 * exception inside a ResourceAccessException, so the type has to be searched for.
 */
final class BankFailureClassifier {

    private static final int MAX_CAUSE_DEPTH = 10;

    private BankFailureClassifier() {
    }

    /** The request was sent but no answer arrived in time (read timeout). Connect timeouts do NOT count. */
    static boolean isReadTimeout(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof HttpConnectTimeoutException) {
                return false;
            }
            if (current instanceof HttpTimeoutException || current instanceof SocketTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /** The bank could not even be reached, so a create request cannot have been processed. */
    static boolean isConnectFailure(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof ConnectException
                    || current instanceof HttpConnectTimeoutException
                    || current instanceof UnknownHostException
                    || current instanceof NoRouteToHostException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
