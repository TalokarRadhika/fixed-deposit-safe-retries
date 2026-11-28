package com.eightbyte.fixeddeposit.connector.dto;

/** JSON returned by the bank for a create or a status call. */
public record BankTransactionResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason) {
}
