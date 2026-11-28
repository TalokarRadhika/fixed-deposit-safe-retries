package com.eightbyte.fixeddeposit.util;

/** Masks an account number so only the last four digits stay visible: 501234567890 -> XXXXXXXX7890. */
public final class AccountMasker {

    private static final int VISIBLE_DIGITS = 4;

    private AccountMasker() {
    }

    public static String mask(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return null;
        }
        int length = accountNumber.length();
        if (length <= VISIBLE_DIGITS) {
            return "X".repeat(length); // too short to reveal anything safely
        }
        return "X".repeat(length - VISIBLE_DIGITS) + accountNumber.substring(length - VISIBLE_DIGITS);
    }
}
