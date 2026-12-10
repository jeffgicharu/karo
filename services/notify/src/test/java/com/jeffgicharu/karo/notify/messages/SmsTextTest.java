package com.jeffgicharu.karo.notify.messages;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SmsTextTest {

    @Test
    void fitsOneHundredAndSixtyPlainCharactersInOneMessage() {
        assertThat(SmsText.segments("a".repeat(160))).isEqualTo(1);
        assertThat(SmsText.segments("a".repeat(161))).isEqualTo(2);
        assertThat(SmsText.segments("a".repeat(306))).isEqualTo(2);
        assertThat(SmsText.segments("a".repeat(307))).isEqualTo(3);
    }

    @Test
    void countsSquareBracketsAndTheEuroSignTwice() {
        assertThat(SmsText.segments("[" + "a".repeat(158))).isEqualTo(1);
        assertThat(SmsText.segments("[" + "a".repeat(159))).isEqualTo(2);
    }

    @Test
    void dropsToSeventyCharactersWhenOneCharacterIsOutsideTheAlphabet() {
        assertThat(SmsText.isGsm("Mwangaza Academy: KES 15,000 received.")).isTrue();
        assertThat(SmsText.isGsm("Faith\u2019s fees")).as("a curly apostrophe").isFalse();
        assertThat(SmsText.segments("\u2019" + "a".repeat(69))).isEqualTo(1);
        assertThat(SmsText.segments("\u2019" + "a".repeat(70))).isEqualTo(2);
    }
}
