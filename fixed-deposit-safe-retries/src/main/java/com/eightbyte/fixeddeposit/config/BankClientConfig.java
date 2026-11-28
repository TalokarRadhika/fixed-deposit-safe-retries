package com.eightbyte.fixeddeposit.config;

import com.eightbyte.fixeddeposit.exception.BankConnectionException;
import com.eightbyte.fixeddeposit.exception.BankUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.net.http.HttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Builds the HTTP client, the circuit breaker and the status-read retry used by the BankConnector. */
@Configuration
public class BankClientConfig {

    /**
     * RestClient on top of the JDK HttpClient. The JDK client never replays a POST by itself, so
     * a create call can only ever leave this service once per request.
     */
    @Bean
    public RestClient bankRestClient(RestClient.Builder restClientBuilder, BankProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        return restClientBuilder
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * "Open after N failed bank calls in a row": a count-based window of size N that needs 100%
     * failures. Window size == minimum calls == threshold, so the breaker opens only when the
     * last N recorded calls all failed.
     */
    @Bean
    public CircuitBreaker bankCircuitBreaker(BankProperties properties) {
        BankProperties.CircuitBreakerSettings settings = properties.circuitBreaker();
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.failureThreshold())
                .minimumNumberOfCalls(settings.failureThreshold())
                .failureRateThreshold(100f)
                .waitDurationInOpenState(settings.waitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordExceptions(BankUnavailableException.class)
                .build();
        return CircuitBreaker.of("bank", config);
    }

    /** Retry for status READS only. It is never applied to the create call. */
    @Bean
    public Retry statusReadRetry(BankProperties properties) {
        BankProperties.StatusReadRetrySettings settings = properties.statusReadRetry();
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(settings.maxAttempts())
                .waitDuration(settings.waitDuration())
                .retryExceptions(BankConnectionException.class)
                .build();
        return Retry.of("bankStatusRead", config);
    }
}
