package com.jeffgicharu.karo.ledger.domain.matching;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AccountReferencesTest {

    @ParameterizedTest
    @CsvSource({"MA-2023-0142, MA20230142", "ma 2023 0142, MA20230142", "Ma/2023/0142, MA20230142", "4521, 4521"})
    void ignoresCaseSpacesAndPunctuation(String typed, String key) {
        assertThat(AccountReferences.normalise(typed)).isEqualTo(key);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "--/"})
    void givesAnEmptyKeyWhenNothingMeaningfulWasTyped(String typed) {
        assertThat(AccountReferences.normalise(typed)).isEmpty();
    }
}
