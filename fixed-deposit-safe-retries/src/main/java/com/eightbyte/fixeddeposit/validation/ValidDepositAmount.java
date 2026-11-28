package com.eightbyte.fixeddeposit.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The amount must be a whole number and at least the configured minimum (deposit.min-amount). */
@Documented
@Constraint(validatedBy = DepositAmountValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidDepositAmount {

    String message() default "amount is invalid";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
