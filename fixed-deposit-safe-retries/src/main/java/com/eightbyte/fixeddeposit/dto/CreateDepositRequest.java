package com.eightbyte.fixeddeposit.dto;

import com.eightbyte.fixeddeposit.util.AccountMasker;
import com.eightbyte.fixeddeposit.validation.ValidDepositAmount;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

/**
 * Body of POST /v1/deposits. Each field has constraints that produce at most one error per field
 * (null is caught by @NotNull / @NotBlank, bad content by the other constraint).
 */
public record CreateDepositRequest(

        @NotBlank(message = "customerRef is required")
        String customerRef,

        @NotNull(message = "sourceAccount is required")
        @Pattern(regexp = "\\d{9,18}", message = "sourceAccount must be 9 to 18 digits")
        String sourceAccount,

        @NotNull(message = "amount is required")
        @ValidDepositAmount
        BigDecimal amount,

        @NotNull(message = "tenureMonths is required")
        @Min(value = 6, message = "tenureMonths must be between 6 and 60")
        @Max(value = 60, message = "tenureMonths must be between 6 and 60")
        Integer tenureMonths) {

    /** Never print the full account number, even by accident. */
    @Override
    public String toString() {
        return "CreateDepositRequest[sourceAccount=" + AccountMasker.mask(sourceAccount) + "]";
    }
}
