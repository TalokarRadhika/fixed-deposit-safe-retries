package com.eightbyte.fixeddeposit.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AccountMaskerTest {

    @Test
    void keepsOnlyTheLastFourDigits() {
        assertThat(AccountMasker.mask("501234567890")).isEqualTo("XXXXXXXX7890");
    }

    @Test
    void keepsTheOriginalLength() {
        assertThat(AccountMasker.mask("123456789")).isEqualTo("XXXXX6789");
        assertThat(AccountMasker.mask("123456789012345678")).isEqualTo("XXXXXXXXXXXXXX5678");
    }

    @Test
    void doesNotRevealShortValues() {
        assertThat(AccountMasker.mask("1234")).isEqualTo("XXXX");
    }

    @Test
    void nullOrBlankGivesNull() {
        assertThat(AccountMasker.mask(null)).isNull();
        assertThat(AccountMasker.mask("  ")).isNull();
    }
}
