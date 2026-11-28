package com.eightbyte.fixeddeposit.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Bonus: the circuit breaker state is visible on an Actuator endpoint. */
class CircuitBreakerEndpointTest extends AbstractIntegrationTest {

    @Autowired
    CircuitBreakerEndpointTest(TestRestTemplate rest, FakeBankService fakeBank, CircuitBreaker bankCircuitBreaker,
                               TransactionReferenceGenerator referenceGenerator) {
        super(rest, fakeBank, bankCircuitBreaker, referenceGenerator);
    }

    @Test
    @DisplayName("Actuator shows CLOSED at first and OPEN after five bank failures")
    void endpointReflectsTheBreakerState() {
        ResponseEntity<JsonNode> before = rest.getForEntity("/actuator/bankcircuitbreaker", JsonNode.class);
        assertThat(before.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(before.getBody().get("state").asText()).isEqualTo("CLOSED");

        for (int i = 1; i <= 5; i++) {
            postDeposit(CLIENT_ID, "actuator-" + i, depositBody(500));
        }

        ResponseEntity<JsonNode> after = rest.getForEntity("/actuator/bankcircuitbreaker", JsonNode.class);
        assertThat(after.getBody().get("state").asText()).isEqualTo("OPEN");
        assertThat(after.getBody().get("failedCalls").asInt()).isEqualTo(5);
    }
}
