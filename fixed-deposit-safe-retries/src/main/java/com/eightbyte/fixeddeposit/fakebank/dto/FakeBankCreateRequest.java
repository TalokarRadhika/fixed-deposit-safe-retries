package com.eightbyte.fixeddeposit.fakebank.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** What the fake bank accepts on POST /fake-bank/fd. */
public record FakeBankCreateRequest(
        @NotBlank @Size(min = 20, max = 20) String transactionRef,
        String customerRef,
        String sourceAccount,
        @NotNull BigDecimal amount,
        Integer tenureMonths) {

    @Override
    public String toString() {
        return "FakeBankCreateRequest[transactionRef=" + transactionRef + "]"; // no account number
    }
}
