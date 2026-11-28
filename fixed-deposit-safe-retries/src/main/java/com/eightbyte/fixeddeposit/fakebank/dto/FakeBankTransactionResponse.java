package com.eightbyte.fixeddeposit.fakebank.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A recorded transaction. Null fields are left out of the JSON. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FakeBankTransactionResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason) {
}
