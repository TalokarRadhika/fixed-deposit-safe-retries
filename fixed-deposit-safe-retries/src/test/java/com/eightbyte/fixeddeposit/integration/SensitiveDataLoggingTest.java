package com.eightbyte.fixeddeposit.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

/** Scenario 11: whatever happens, the logs never contain the full account number (or other customer data). */
class SensitiveDataLoggingTest extends AbstractIntegrationTest {

    private static final String SUMMARY_LOGGER_SUFFIX = "RequestSummaryLoggingFilter";

    private final CapturingAppender appender = new CapturingAppender();
    private Logger rootLogger;

    @Autowired
    SensitiveDataLoggingTest(TestRestTemplate rest, FakeBankService fakeBank, CircuitBreaker bankCircuitBreaker,
                             TransactionReferenceGenerator referenceGenerator) {
        super(rest, fakeBank, bankCircuitBreaker, referenceGenerator);
    }

    @BeforeEach
    void attachAppender() {
        rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        appender.setContext(rootLogger.getLoggerContext());
        appender.start();
        rootLogger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        rootLogger.detachAppender(appender);
        appender.stop();
    }

    @Test
    @DisplayName("Scenario 11: logs contain no full account number, no customer data, and one summary line per request")
    void scenario11_logsNeverContainTheFullAccountNumber() {
        String accountA = "501234567890";
        String accountB = "987654321098765";
        String invalidAccount = "7654321"; // only 7 digits: rejected, but must still not be logged

        postDeposit(CLIENT_ID, "log-success", depositBody(25000, accountA));
        postDeposit(CLIENT_ID, "log-failed", depositBody(13, accountA));
        postDeposit(CLIENT_ID, "log-bank-down", depositBody(500, accountB));
        postDeposit(CLIENT_ID, "log-invalid", depositBody(25000, invalidAccount));

        await().atMost(Duration.ofSeconds(5)).until(() -> summaryLines().size() == 4);

        List<String> everything = appender.texts();
        for (String text : everything) {
            assertThat(text).doesNotContain(accountA).doesNotContain(accountB)
                    .doesNotContain(invalidAccount).doesNotContain("CUST-1001");
        }

        List<String> summaries = summaryLines();
        assertThat(summaries).hasSize(4);
        for (String line : summaries) {
            assertThat(line).contains("transactionRef=").contains("outcome=").contains("timeTakenMs=");
        }
        assertThat(summaries.get(0)).contains("outcome=SUCCESS")
                .contains("transactionRef=" + referenceGenerator.generate(CLIENT_ID, "log-success"));
        assertThat(summaries.get(1)).contains("outcome=FAILED");
        assertThat(summaries.get(2)).contains("outcome=BANK_UNAVAILABLE");
        assertThat(summaries.get(3)).contains("outcome=VALIDATION_ERROR");
    }

    @Test
    @DisplayName("Scenario 11: the masked account in the response keeps only the last four digits")
    void scenario11_responseMasksTheAccount() {
        var response = postDeposit(CLIENT_ID, "log-mask", depositBody(25000, "987654321098765"));

        String masked = response.getBody().get("maskedSourceAccount").asText();
        assertThat(masked).isEqualTo("XXXXXXXXXXX8765").doesNotContain("987654321");
        assertThat(response.getBody().toString()).doesNotContain("987654321098765");
    }

    private List<String> summaryLines() {
        return appender.textsOfLoggersEndingWith(SUMMARY_LOGGER_SUFFIX);
    }

    /** Collects every log event produced anywhere in the application while the test runs. */
    private static final class CapturingAppender extends AppenderBase<ILoggingEvent> {

        private final List<Map.Entry<String, String>> events = new CopyOnWriteArrayList<>();

        @Override
        protected void append(ILoggingEvent event) {
            String text = event.getFormattedMessage();
            if (event.getThrowableProxy() != null) {
                text = text + "\n" + ThrowableProxyUtil.asString(event.getThrowableProxy());
            }
            events.add(Map.entry(event.getLoggerName(), text));
        }

        List<String> texts() {
            return events.stream().map(Map.Entry::getValue).toList();
        }

        List<String> textsOfLoggersEndingWith(String suffix) {
            return events.stream()
                    .filter(entry -> entry.getKey().endsWith(suffix))
                    .map(Map.Entry::getValue)
                    .toList();
        }
    }
}
