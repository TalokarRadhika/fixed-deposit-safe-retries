package com.eightbyte.fixeddeposit.service;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Builds the bank's 20-character transactionRef from the caller and its idempotency key.
 * Same input always gives the same output, so a retry reaches the same bank record.
 */
@Component
public class TransactionReferenceGenerator {

    private static final String PREFIX = "FD";
    private static final int HEX_CHARACTERS = 18;

    public String generate(String clientId, String idempotencyKey) {
        UUID nameBasedUuid = UUID.nameUUIDFromBytes(
                (clientId + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8));
        String hex = nameBasedUuid.toString().replace("-", "");
        return PREFIX + hex.substring(0, HEX_CHARACTERS);
    }
}
