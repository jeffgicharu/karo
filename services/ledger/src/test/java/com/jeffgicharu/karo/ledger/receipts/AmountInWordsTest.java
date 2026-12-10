package com.jeffgicharu.karo.ledger.receipts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AmountInWordsTest {

    @Test
    void writesAmountsTheWayAReceiptDoes() {
        assertThat(AmountInWords.shillings(1_500_000)).isEqualTo("Fifteen thousand shillings only");
        assertThat(AmountInWords.shillings(2_650_050))
                .isEqualTo("Twenty-six thousand, five hundred shillings and fifty cents only");
        assertThat(AmountInWords.shillings(101_500)).isEqualTo("One thousand and fifteen shillings only");
        assertThat(AmountInWords.shillings(100)).isEqualTo("One shilling only");
        assertThat(AmountInWords.shillings(1)).isEqualTo("Zero shillings and one cent only");
        assertThat(AmountInWords.shillings(123_456_789_00L))
                .isEqualTo("One hundred and twenty-three million, four hundred and fifty-six thousand,"
                        + " seven hundred and eighty-nine shillings only");
    }

    @Test
    void keepsNamesPrintableInTheStandardFonts() {
        assertThat(ReceiptPdf.plain("Zoë Wanjikũ O\u2019Brien")).isEqualTo("Zoë Wanjiku O'Brien");
        assertThat(ReceiptPdf.plain("\u738b")).isEqualTo("?");
    }
}
