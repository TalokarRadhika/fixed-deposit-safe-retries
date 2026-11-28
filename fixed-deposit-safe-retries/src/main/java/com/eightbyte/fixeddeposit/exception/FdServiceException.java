package com.eightbyte.fixeddeposit.exception;

import com.eightbyte.fixeddeposit.dto.RejectType;
import org.springframework.http.HttpStatus;

/**
 * Base class for every error this service reports to its callers. The GlobalExceptionHandler turns
 * it into the single error JSON shape. The message is caller-facing, so it must never contain
 * customer data.
 */
public abstract class FdServiceException extends RuntimeException {

    private final HttpStatus httpStatus;
    private final String reasonCode;
    private final RejectType rejectType;
    private String transactionRef;

    protected FdServiceException(HttpStatus httpStatus, String reasonCode, RejectType rejectType,
                                 String message, String transactionRef, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
        this.reasonCode = reasonCode;
        this.rejectType = rejectType;
        this.transactionRef = transactionRef;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public RejectType getRejectType() {
        return rejectType;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    /** The connector does not know the reference, the service does: it attaches it before rethrowing. */
    public FdServiceException withTransactionRef(String ref) {
        this.transactionRef = ref;
        return this;
    }
}
