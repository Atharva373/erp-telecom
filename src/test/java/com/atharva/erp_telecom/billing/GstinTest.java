package com.atharva.erp_telecom.billing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class GstinTest {

    @ParameterizedTest
    @ValueSource(strings = {"27AAPFU0939F1ZV", "29ABCDE1234F1ZW", "27ABCDE1234F1Z0"})
    void acceptsACorrectNumber(String gstin) {
        assertThat(Gstin.isValid(gstin)).isTrue();
    }

    /** A wrong check character, one wrong digit, two swapped digits, too short, too long, lower case. */
    @ParameterizedTest
    @ValueSource(strings = {"27AAPFU0939F1ZA", "27AAPFU0938F1ZV", "27AAPFU0993F1ZV", "27AAPFU0939F1Z",
            "27AAPFU0939F1ZVV", "27aapfu0939f1zv", ""})
    void refusesATypingMistake(String gstin) {
        assertThat(Gstin.isValid(gstin)).isFalse();
    }
}
