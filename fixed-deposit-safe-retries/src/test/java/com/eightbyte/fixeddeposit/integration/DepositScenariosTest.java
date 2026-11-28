package com.eightbyte.fixeddeposit.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * The 11 scenarios of the assignment (scenario 11, logging, is in SensitiveDataLoggingTest).
 * Each test calls the deposit API over HTTP; the deposit service calls the fake bank over HTTP.
 * The fake bank's counters show what the "bank" really received.
 */
class DepositScenariosTest extends AbstractIntegrationTest {

    @Autowired
    DepositScenariosTest(TestRestTemplate rest, FakeBankService fakeBank, CircuitBreaker bankCircuitBreaker,
                         TransactionReferenceGenerator referenceGenerator) {
        super(rest, fakeBank, bankCircuitBreaker, referenceGenerator);
    }

    @Test
    @DisplayName("Scenario 1: valid request, amount 25000 -> 200 SUCCESS with FD number and masked account")
    void scenario01_validRequestSucceeds() {
        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-1", depositBody(25000));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body.get("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.get("fdAccountNumber").asText()).isEqualTo("FD9000001234");
        assertThat(body.get("maskedSourceAccount").asText()).isEqualTo("XXXXXXXX7890");
        assertThat(body.get("reasonCode").isNull()).isTrue();
        assertThat(body.get("transactionRef").asText())
                .hasSize(20)
                .isEqualTo(referenceGenerator.generate(CLIENT_ID, "key-1"));
        assertThat(fakeBank.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 2: same request, same Idempotency-Key -> same SUCCESS, bank create NOT called again")
    void scenario02_sameKeyReturnsSameResultWithoutSecondCreate() {
        ResponseEntity<JsonNode> first = postDeposit(CLIENT_ID, "key-2", depositBody(25000));
        ResponseEntity<JsonNode> second = postDeposit(CLIENT_ID, "key-2", depositBody(25000));

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(second.getBody().get("fdAccountNumber").asText())
                .isEqualTo(first.getBody().get("fdAccountNumber").asText());
        assertThat(second.getBody().get("transactionRef").asText())
                .isEqualTo(first.getBody().get("transactionRef").asText());

        assertThat(fakeBank.getCreateCallCount()).as("bank create calls").isEqualTo(1);
        assertThat(fakeBank.getTransactionCount()).as("FDs opened").isEqualTo(1);
        assertThat(fakeBank.getStatusCallCount()).as("every request asks the status API first").isEqualTo(2);
    }

    @Test
    @DisplayName("Scenario 3: amount 13 -> 200 FAILED INSUFFICIENT_FUNDS; retry returns the same result")
    void scenario03_insufficientFundsIsRecordedAndRepeatable() {
        ResponseEntity<JsonNode> first = postDeposit(CLIENT_ID, "key-3", depositBody(13));
        ResponseEntity<JsonNode> retry = postDeposit(CLIENT_ID, "key-3", depositBody(13));

        for (ResponseEntity<JsonNode> response : java.util.List.of(first, retry)) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody().get("status").asText()).isEqualTo("FAILED");
            assertThat(response.getBody().get("reasonCode").asText()).isEqualTo("INSUFFICIENT_FUNDS");
            assertThat(response.getBody().get("fdAccountNumber").isNull()).isTrue();
            assertThat(response.getBody().get("maskedSourceAccount").asText()).isEqualTo("XXXXXXXX7890");
        }
        assertThat(fakeBank.getCreateCallCount()).as("retry must not call create again").isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 4: amount 999 (slow bank) -> 202 PENDING with the transactionRef")
    void scenario04_slowBankGivesPending() {
        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-4", depositBody(999));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody().get("status").asText()).isEqualTo("PENDING");
        assertThat(response.getBody().get("transactionRef").asText())
                .isEqualTo(referenceGenerator.generate(CLIENT_ID, "key-4"));
        assertThat(response.getBody().get("fdAccountNumber").isNull()).isTrue();
        // The point of the scenario: the bank DID record the FD even though we timed out
        assertThat(fakeBank.getTransactionCount()).isEqualTo(1);
        assertThat(fakeBank.getCreateCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 5: retry of scenario 4 -> 200 SUCCESS via the status API, no second FD")
    void scenario05_retryAfterTimeoutFindsTheRecordedSuccess() {
        ResponseEntity<JsonNode> firstAttempt = postDeposit(CLIENT_ID, "key-5", depositBody(999));
        assertThat(firstAttempt.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<JsonNode> retry = postDeposit(CLIENT_ID, "key-5", depositBody(999));

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(retry.getBody().get("fdAccountNumber").asText()).isEqualTo("FD9000001234");
        assertThat(retry.getBody().get("transactionRef").asText())
                .isEqualTo(firstAttempt.getBody().get("transactionRef").asText());
        assertThat(fakeBank.getCreateCallCount()).as("create was called only by the first attempt").isEqualTo(1);
        assertThat(fakeBank.getTransactionCount()).as("only one FD exists").isEqualTo(1);
    }

    @Test
    @DisplayName("Scenario 6: amount 500 (bank down) -> 503 BANK_UNAVAILABLE SOFT")
    void scenario06_bankDownGives503() {
        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-6", depositBody(500));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        JsonNode body = response.getBody();
        assertThat(body.get("reasonCode").asText()).isEqualTo("BANK_UNAVAILABLE");
        assertThat(body.get("rejectType").asText()).isEqualTo("SOFT");
        assertThat(body.get("message").asText()).isEqualTo("Bank system is unavailable");
        assertThat(body.get("transactionRef").asText()).isEqualTo(referenceGenerator.generate(CLIENT_ID, "key-6"));
        assertThat(body.get("errors").isArray()).isTrue();
        assertThat(body.get("errors")).isEmpty();
        assertThat(fakeBank.getTransactionCount()).as("nothing recorded when the bank is down").isZero();
    }

    @Test
    @DisplayName("Scenario 7: bank down 5 times in a row -> next request answers 503 without calling the bank")
    void scenario07_circuitBreakerOpensAfterFiveFailures() {
        for (int i = 1; i <= 5; i++) {
            ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "down-" + i, depositBody(500));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int createCallsBefore = fakeBank.getCreateCallCount();
        int statusCallsBefore = fakeBank.getStatusCallCount();
        assertThat(createCallsBefore).isEqualTo(5);

        ResponseEntity<JsonNode> sixth = postDeposit(CLIENT_ID, "down-6", depositBody(500));
        ResponseEntity<JsonNode> validRequestWhileOpen = postDeposit(CLIENT_ID, "fine-1", depositBody(25000));
        ResponseEntity<JsonNode> statusWhileOpen = getDeposit("FD0000000000000000");

        for (ResponseEntity<JsonNode> response : java.util.List.of(sixth, validRequestWhileOpen, statusWhileOpen)) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(response.getBody().get("reasonCode").asText()).isEqualTo("BANK_UNAVAILABLE");
            assertThat(response.getBody().get("rejectType").asText()).isEqualTo("SOFT");
        }
        assertThat(fakeBank.getCreateCallCount()).as("no create call while open").isEqualTo(createCallsBefore);
        assertThat(fakeBank.getStatusCallCount()).as("no status call while open").isEqualTo(statusCallsBefore);
    }

    @Test
    @DisplayName("Scenario 8: invalid input (tenureMonths 3) -> 400 with a field error, HARD")
    void scenario08_invalidInputGives400WithFieldErrors() {
        Map<String, Object> body = depositBody(25000);
        body.put("tenureMonths", 3);

        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-8", body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode error = response.getBody();
        assertThat(error.get("reasonCode").asText()).isEqualTo("VALIDATION_ERROR");
        assertThat(error.get("rejectType").asText()).isEqualTo("HARD");
        assertThat(error.get("errors")).hasSize(1);
        assertThat(error.get("errors").get(0).get("field").asText()).isEqualTo("tenureMonths");
        assertThat(fakeBank.getStatusCallCount() + fakeBank.getCreateCallCount())
                .as("invalid input must not reach the bank").isZero();
    }

    @Test
    @DisplayName("Scenario 8b: every invalid field gets exactly one error")
    void scenario08_oneErrorPerInvalidField() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerRef", "");
        body.put("sourceAccount", "12345");
        body.put("amount", 5);
        body.put("tenureMonths", 70);

        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-8b", body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode errors = response.getBody().get("errors");
        assertThat(errors).hasSize(4);
        java.util.Set<String> fields = new java.util.TreeSet<>();
        errors.forEach(error -> fields.add(error.get("field").asText()));
        assertThat(fields).containsExactly("amount", "customerRef", "sourceAccount", "tenureMonths");
    }

    @Test
    @DisplayName("Scenario 8c: missing fields and a non-whole amount are rejected")
    void scenario08_missingFieldsAndNonWholeAmount() {
        ResponseEntity<JsonNode> missing = postDeposit(CLIENT_ID, "key-8c", new LinkedHashMap<>());
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missing.getBody().get("errors")).hasSize(4);

        Map<String, Object> fractional = depositBody(25000);
        fractional.put("amount", 100.5);
        ResponseEntity<JsonNode> response = postDeposit(CLIENT_ID, "key-8d", fractional);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("errors").get(0).get("field").asText()).isEqualTo("amount");
    }

    @Test
    @DisplayName("Scenario 9: missing Idempotency-Key (or X-Client-Id) -> 400")
    void scenario09_missingHeadersGive400() {
        ResponseEntity<JsonNode> noKey = postDeposit(CLIENT_ID, null, depositBody(25000));
        assertThat(noKey.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(noKey.getBody().get("reasonCode").asText()).isEqualTo("VALIDATION_ERROR");
        assertThat(noKey.getBody().get("rejectType").asText()).isEqualTo("HARD");
        assertThat(noKey.getBody().get("errors").get(0).get("field").asText()).isEqualTo("Idempotency-Key");

        ResponseEntity<JsonNode> noClient = postDeposit(null, "key-9", depositBody(25000));
        assertThat(noClient.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(noClient.getBody().get("errors").get(0).get("field").asText()).isEqualTo("X-Client-Id");

        assertThat(fakeBank.getStatusCallCount() + fakeBank.getCreateCallCount()).isZero();
    }

    @Test
    @DisplayName("Scenario 10: GET /v1/deposits/{ref} for an unknown ref -> 404")
    void scenario10_unknownReferenceGives404() {
        ResponseEntity<JsonNode> response = getDeposit("FD0000000000000000");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("reasonCode").asText()).isEqualTo("NOT_FOUND");
        assertThat(response.getBody().get("rejectType").asText()).isEqualTo("HARD");
        assertThat(response.getBody().get("transactionRef").asText()).isEqualTo("FD0000000000000000");
    }

    @Test
    @DisplayName("Status API: a known reference returns the bank's result")
    void statusApiReturnsTheBanksResult() {
        ResponseEntity<JsonNode> created = postDeposit(CLIENT_ID, "key-status", depositBody(25000));
        String ref = created.getBody().get("transactionRef").asText();

        ResponseEntity<JsonNode> status = getDeposit(ref);

        assertThat(status.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(status.getBody().get("status").asText()).isEqualTo("SUCCESS");
        assertThat(status.getBody().get("fdAccountNumber").asText())
                .isEqualTo(created.getBody().get("fdAccountNumber").asText());
        assertThat(status.getBody().get("maskedSourceAccount").isNull())
                .as("the bank's status reply carries no account number").isTrue();
    }

    @Test
    @DisplayName("Status API: after a timed-out create, GET shows the FD that the bank opened")
    void statusApiShowsTheFdAfterATimeout() {
        ResponseEntity<JsonNode> pending = postDeposit(CLIENT_ID, "key-status-2", depositBody(999));
        assertThat(pending.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<JsonNode> status = getDeposit(pending.getBody().get("transactionRef").asText());

        assertThat(status.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(status.getBody().get("status").asText()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("Different clients may use the same Idempotency-Key without clashing")
    void sameKeyFromDifferentClientsGivesDifferentDeposits() {
        ResponseEntity<JsonNode> a = postDeposit("client-a", "shared-key", depositBody(25000));
        ResponseEntity<JsonNode> b = postDeposit("client-b", "shared-key", depositBody(25000));

        assertThat(a.getBody().get("transactionRef").asText()).isNotEqualTo(b.getBody().get("transactionRef").asText());
        assertThat(fakeBank.getTransactionCount()).isEqualTo(2);
    }
}
