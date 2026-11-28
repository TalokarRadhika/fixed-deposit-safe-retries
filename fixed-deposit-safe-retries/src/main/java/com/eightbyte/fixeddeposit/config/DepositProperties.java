package com.eightbyte.fixeddeposit.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Business rules, bound from "deposit.*". */
@ConfigurationProperties(prefix = "deposit")
public record DepositProperties(BigDecimal minAmount) {
}
