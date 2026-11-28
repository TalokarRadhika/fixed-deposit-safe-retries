package com.eightbyte.fixeddeposit.actuator;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;

/** GET /actuator/bankcircuitbreaker: shows whether the bank circuit is CLOSED, OPEN or HALF_OPEN. */
@Component
@Endpoint(id = "bankcircuitbreaker")
public class BankCircuitBreakerEndpoint {

    private final CircuitBreaker circuitBreaker;

    public BankCircuitBreakerEndpoint(CircuitBreaker bankCircuitBreaker) {
        this.circuitBreaker = bankCircuitBreaker;
    }

    @ReadOperation
    public Map<String, Object> state() {
        CircuitBreaker.Metrics metrics = circuitBreaker.getMetrics();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", circuitBreaker.getName());
        result.put("state", circuitBreaker.getState().name());
        result.put("bufferedCalls", metrics.getNumberOfBufferedCalls());
        result.put("failedCalls", metrics.getNumberOfFailedCalls());
        result.put("notPermittedCalls", metrics.getNumberOfNotPermittedCalls());
        return result;
    }
}
