package com.jeffgicharu.karo.intake.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class PayerPhoneTest {

    @ParameterizedTest
    @ValueSource(strings = {"254712345678", "+254712345678", "0712345678", "712345678", "0712 345 678", "0712-345-678"})
    void normalisesFullKenyanNumbersAndHashesThem(String raw) {
        PayerPhone phone = PayerPhone.parse(raw);

        assertThat(phone.number()).isEqualTo("254712345678");
        assertThat(phone.sha256()).isEqualTo(PayerPhone.hash("254712345678"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"254110123456", "0110123456"})
    void acceptsTheNewerOneHundredAndTenPrefixes(String raw) {
        assertThat(PayerPhone.parse(raw).number()).isEqualTo("254110123456");
    }

    @ParameterizedTest
    @ValueSource(strings = {"25470****149", "2547 ***** 149"})
    void keepsMaskedNumbersWithoutInventingAHash(String raw) {
        PayerPhone phone = PayerPhone.parse(raw);

        assertThat(phone.number()).isEqualTo(raw.replace(" ", ""));
        assertThat(phone.sha256()).isNull();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855",
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
            })
    void recognisesSafaricomHashedNumbers(String raw) {
        PayerPhone phone = PayerPhone.parse(raw);

        assertThat(phone.number()).isNull();
        assertThat(phone.sha256()).isEqualTo(raw.toLowerCase());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"not a phone", "12345", "254812345678"})
    void treatsAnythingElseAsUnknown(String raw) {
        assertThat(PayerPhone.parse(raw)).isEqualTo(PayerPhone.UNKNOWN);
    }

    @Test
    void hashesTheWaySafaricomDoes() {
        // SHA-256 of the UTF-8 text "254708374149", Daraja's documented sandbox test number.
        assertThat(PayerPhone.hash("254708374149"))
                .isEqualTo("bbff37cea44ac0b2d964ee0dfb8d2df8513dc7ba1b36129a929fc3fbd6dd4af4");
    }
}
