package com.eightbyte.fixeddeposit.dto;

import java.util.List;

/** The one error shape used for every error. */
public record ApiErrorResponse(
        String reasonCode,
        String message,
        RejectType rejectType,
        String transactionRef,
        List<FieldErrorDetail> errors) {
}
