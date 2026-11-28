package com.eightbyte.fixeddeposit.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The fake bank's own HTTP behaviour, called directly. */
class FakeBankApiTest extends AbstractIntegrationTest {

    @Autowired
    FakeBankApiTest(TestRestTemplate rest, FakeBankService fakeBank, CircuitBreaker bankCircuitBreaker,
                    TransactionReferenceGenerator referenceGenerator) {
        super(rest, fakeBank, bankCircuitBreaker, referenceGenerator);
    }

    private static String ref(int n) {
        return String.format("FD%018d", n); // exactly 20 characters
    }

    private static Map<String, Object> createBody(String transactionRef, long amount) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transactionRef", transactionRef);
        body.put("customerRef", "CUST-1001");
        body.put("sourceAccount", ACCOUNT);
        body.put("amount", amount);
        body.put("tenureMonths", 12);
        return body;
    }

    private ResponseEntity<JsonNode> createFd(String transactionRef, long amount) {
        return rest.exchange("/fake-bank/fd", HttpMethod.POST,
                new HttpEntity<>(createBody(transactionRef, amount)), JsonNode.class);
    }

    private ResponseEntity<JsonNode> status(String transactionRef) {
        return rest.getForEntity("/fake-bank/transactions/{ref}", JsonNode.class, transactionRef);
    }

    @Test
    @DisplayName("Normal amount: 200 SUCCESS with an FD number, and the status API finds it")
    void normalSuccess() {
        ResponseEntity<JsonNode> response = createFd(ref(1), 25000);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("transactionRef").asText()).isEqualTo(ref(1));
        assertThat(response.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(response.getBody().get("fdAccountNumber").asText()).isEqualTo("FD9000001234");

        ResponseEntity<JsonNode> found = status(ref(1));
        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(found.getBody()).isEqualTo(response.getBody());
    }

    @Test
    @DisplayName("Same transactionRef twice: 409 DUPLICATE_TRANSACTION and nothing new is opened")
    void duplicateTransactionRef() {
        createFd(ref(2), 25000);

        ResponseEntity<JsonNode> duplicate = createFd(ref(2), 25000);

        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicate.getBody().get("code").asText()).isEqualTo("DUPLICATE_TRANSACTION");
        assertThat(fakeBank.getTransactionCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Amount 13: 200 FAILED INSUFFICIENT_FUNDS, recorded so the status API finds it")
    void insufficientFundsIsRecorded() {
        ResponseEntity<JsonNode> response = createFd(ref(3), 13);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("status").asText()).isEqualTo("FAILED");
        assertThat(response.getBody().get("reason").asText()).isEqualTo("INSUFFICIENT_FUNDS");

        ResponseEntity<JsonNode> found = status(ref(3));
        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(found.getBody().get("status").asText()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("Amount 500: 503 and NOTHING is recorded")
    void bankDownRecordsNothing() {
        ResponseEntity<JsonNode> response = createFd(ref(4), 500);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(fakeBank.getTransactionCount()).isZero();
        ResponseEntity<JsonNode> found = status(ref(4));
        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(found.getBody().get("code").asText()).isEqualTo("NOT_FOUND");
    }

    @Test
    @DisplayName("Unknown transactionRef: 404 NOT_FOUND")
    void unknownReference() {
        ResponseEntity<JsonNode> found = status(ref(5));

        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(found.getBody().get("code").asText()).isEqualTo("NOT_FOUND");
    }

    @Test
    @DisplayName("Amount 999: the FD is recorded first, the answer comes later")
    void slowBankRecordsBeforeAnswering() throws Exception {
        CompletableFuture<ResponseEntity<JsonNode>> slowCall =
                CompletableFuture.supplyAsync(() -> createFd(ref(6), 999));

        // While the slow request is still waiting, the status API already shows SUCCESS
        await().atMost(Duration.ofSeconds(2))
                .until(() -> status(ref(6)).getStatusCode() == HttpStatus.OK);
        assertThat(slowCall).isNotDone();
        assertThat(status(ref(6)).getBody().get("status").asText()).isEqualTo("SUCCESS");

        ResponseEntity<JsonNode> answer = slowCall.get(15, TimeUnit.SECONDS);
        assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(answer.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(fakeBank.getTransactionCount()).isEqualTo(1);
    }
}
