package com.eightbyte.fixeddeposit.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Writes exactly ONE line per /v1 request: transactionRef, outcome, status and time taken.
 * It never touches headers or the request body, so nothing sensitive can end up in the line.
 */
@Component
public class RequestSummaryLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestSummaryLoggingFilter.class);
    private static final int MAX_REF_LENGTH = 64;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long startNanos = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long timeTakenMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            String transactionRef = sanitize((String) request.getAttribute(RequestLogContext.TRANSACTION_REF));
            String outcome = (String) request.getAttribute(RequestLogContext.OUTCOME);
            if (outcome == null) {
                outcome = "HTTP_" + response.getStatus();
            }
            log.info("deposit-request transactionRef={} outcome={} httpStatus={} timeTakenMs={}",
                    transactionRef, outcome, response.getStatus(), timeTakenMs);
        }
    }

    /** The GET path variable comes from the caller, so strip anything that could forge extra log lines. */
    private static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9_-]", "_");
        return cleaned.length() > MAX_REF_LENGTH ? cleaned.substring(0, MAX_REF_LENGTH) : cleaned;
    }
}
