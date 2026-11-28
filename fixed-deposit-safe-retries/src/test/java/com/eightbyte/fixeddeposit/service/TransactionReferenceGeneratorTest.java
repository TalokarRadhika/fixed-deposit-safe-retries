package com.eightbyte.fixeddeposit.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransactionReferenceGeneratorTest {

    private final TransactionReferenceGenerator generator = new TransactionReferenceGenerator();

    @Test
    void referenceHasExactly20CharactersAndStartsWithFD() {
        String reference = generator.generate("novio", "key-1");

        assertThat(reference).hasSize(20).startsWith("FD");
        assertThat(reference).matches("FD[0-9a-f]{18}");
    }

    @Test
    void sameClientAndKeyAlwaysGiveTheSameReference() {
        assertThat(generator.generate("novio", "key-1"))
                .isEqualTo(generator.generate("novio", "key-1"));
    }

    @Test
    void differentKeyOrDifferentClientGivesDifferentReference() {
        String base = generator.generate("novio", "key-1");

        assertThat(generator.generate("novio", "key-2")).isNotEqualTo(base);
        assertThat(generator.generate("other-client", "key-1")).isNotEqualTo(base);
    }

    @Test
    void followsTheFormulaFromTheAssignment() {
        String expectedHex = UUID.nameUUIDFromBytes("novio:key-1".getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");

        assertThat(generator.generate("novio", "key-1")).isEqualTo("FD" + expectedHex.substring(0, 18));
    }
}
