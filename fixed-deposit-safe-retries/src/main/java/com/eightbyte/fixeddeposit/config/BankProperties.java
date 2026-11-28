package com.eightbyte.fixeddeposit.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Everything about talking to the bank. Bound from the "bank.*" keys in application.yml. */
@ConfigurationProperties(prefix = "bank")
public record BankProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        CircuitBreakerSettings circuitBreaker,
        StatusReadRetrySettings statusReadRetry) {

    public record CircuitBreakerSettings(int failureThreshold, Duration waitDurationInOpenState) {
    }

    public record StatusReadRetrySettings(int maxAttempts, Duration waitDuration) {
    }
}
