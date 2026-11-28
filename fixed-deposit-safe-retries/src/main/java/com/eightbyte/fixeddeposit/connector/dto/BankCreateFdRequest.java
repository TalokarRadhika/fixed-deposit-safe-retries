package com.eightbyte.fixeddeposit.connector.dto;

import com.eightbyte.fixeddeposit.util.AccountMasker;
import java.math.BigDecimal;

/** JSON sent to POST /fake-bank/fd. Deliberately separate from the fake bank's own classes. */
public record BankCreateFdRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        BigDecimal amount,
        Integer tenureMonths) {

    @Override
    public String toString() {
        return "BankCreateFdRequest[transactionRef=" + transactionRef
                + ", sourceAccount=" + AccountMasker.mask(sourceAccount) + "]";
    }
}
