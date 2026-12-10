package com.jeffgicharu.karo.intake.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AmountsTest {

    @ParameterizedTest
    @CsvSource({"1500, 150000", "1500.00, 150000", "1500.5, 150050", "0.01, 1", "'12,500.00', 1250000", " 75 , 7500"})
    void convertsDecimalTextToMinorUnits(String text, long minor) {
        assertThat(Amounts.toMinorUnits(text)).isEqualTo(minor);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", "10.001", "1e400"})
    void rejectsTextThatIsNotAnAmountInShillingsAndCents(String text) {
        assertThatThrownBy(() -> Amounts.toMinorUnits(text)).isInstanceOf(InvalidPaymentException.class);
    }
}
