package com.eightbyte.fixeddeposit.dto;

/** The one response shape used for every deposit outcome (SUCCESS, FAILED, PENDING). */
public record DepositResponse(
        String transactionRef,
        DepositStatus status,
        String fdAccountNumber,
        String reasonCode,
        String maskedSourceAccount) {
}
