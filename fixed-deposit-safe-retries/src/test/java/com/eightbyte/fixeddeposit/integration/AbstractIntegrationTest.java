package com.eightbyte.fixeddeposit.integration;

import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.ServerSocket;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts the whole application on a real port. The deposit service then calls the fake bank
 * (running in the same application) over real HTTP at that port, exactly like production.
 * All integration tests share one application context; state is reset before every test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ActiveProfiles("test")
abstract class AbstractIntegrationTest {

    static final String CLIENT_ID = "novio";
    static final String ACCOUNT = "501234567890";

    private static final int PORT = findFreePort();

    @DynamicPropertySource
    static void registerPorts(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("bank.base-url", () -> "http://localhost:" + PORT + "/fake-bank");
    }

    protected final TestRestTemplate rest;
    protected final FakeBankService fakeBank;
    protected final CircuitBreaker circuitBreaker;
    protected final TransactionReferenceGenerator referenceGenerator;

    protected AbstractIntegrationTest(TestRestTemplate rest, FakeBankService fakeBank,
                                      CircuitBreaker bankCircuitBreaker,
                                      TransactionReferenceGenerator referenceGenerator) {
        this.rest = rest;
        this.fakeBank = fakeBank;
        this.circuitBreaker = bankCircuitBreaker;
        this.referenceGenerator = referenceGenerator;
    }

    @BeforeEach
    void resetSharedState() {
        fakeBank.reset();
        circuitBreaker.reset();
    }

    // ------------------------------------------------------------------ helpers

    protected ResponseEntity<JsonNode> postDeposit(String clientId, String idempotencyKey, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (clientId != null) {
            headers.set("X-Client-Id", clientId);
        }
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return rest.exchange("/v1/deposits", HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    protected ResponseEntity<JsonNode> getDeposit(String transactionRef) {
        return rest.getForEntity("/v1/deposits/{ref}", JsonNode.class, transactionRef);
    }

    protected static Map<String, Object> depositBody(long amount) {
        return depositBody(amount, ACCOUNT);
    }

    protected static Map<String, Object> depositBody(long amount, String sourceAccount) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerRef", "CUST-1001");
        body.put("sourceAccount", sourceAccount);
        body.put("amount", amount);
        body.put("tenureMonths", 12);
        return body;
    }

    private static int findFreePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("No free port available for the integration tests", e);
        }
    }
}
