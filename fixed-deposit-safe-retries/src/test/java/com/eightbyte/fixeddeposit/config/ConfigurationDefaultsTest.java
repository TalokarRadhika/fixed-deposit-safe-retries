package com.eightbyte.fixeddeposit.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/**
 * Reads the real application.yml (no test overrides) and checks the values the assignment fixes:
 * 2-second read timeout, 5 failures, 30 seconds open, minimum amount 10.
 */
class ConfigurationDefaultsTest {

    private final Properties properties = load();

    private static Properties load() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        return yaml.getObject();
    }

    @Test
    void readTimeoutIsTwoSecondsAndComesFromConfiguration() {
        assertThat(properties.getProperty("bank.read-timeout")).isEqualTo("2000ms");
    }

    @Test
    void circuitBreakerOpensAfterFiveFailuresForThirtySeconds() {
        assertThat(properties.getProperty("bank.circuit-breaker.failure-threshold")).isEqualTo("5");
        assertThat(properties.getProperty("bank.circuit-breaker.wait-duration-in-open-state")).isEqualTo("30s");
    }

    @Test
    void statusReadsGetOneRetryAtMost() {
        assertThat(properties.getProperty("bank.status-read-retry.max-attempts")).isEqualTo("2");
    }

    @Test
    void minimumAmountIsConfigurable() {
        assertThat(properties.getProperty("deposit.min-amount")).isEqualTo("10");
    }
}
