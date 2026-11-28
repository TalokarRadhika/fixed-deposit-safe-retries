package com.eightbyte.fixeddeposit.validation;

import com.eightbyte.fixeddeposit.config.DepositProperties;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.math.BigDecimal;

/**
 * An annotation value cannot come from application.yml, so the limit is read here. Spring creates
 * validators itself, which is why constructor injection works in this class.
 */
public class DepositAmountValidator implements ConstraintValidator<ValidDepositAmount, BigDecimal> {

    private final DepositProperties depositProperties;

    public DepositAmountValidator(DepositProperties depositProperties) {
        this.depositProperties = depositProperties;
    }

    @Override
    public boolean isValid(BigDecimal amount, ConstraintValidatorContext context) {
        if (amount == null) {
            return true; // "required" is reported by @NotNull so there is only one error per field
        }
        String problem = null;
        // 25000.0 is still a whole number; 25000.5 is not
        if (amount.stripTrailingZeros().scale() > 0) {
            problem = "amount must be a whole number";
        } else if (amount.compareTo(depositProperties.minAmount()) < 0) {
            problem = "amount must be at least " + depositProperties.minAmount().toPlainString();
        }
        if (problem == null) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(problem).addConstraintViolation();
        return false;
    }
}
