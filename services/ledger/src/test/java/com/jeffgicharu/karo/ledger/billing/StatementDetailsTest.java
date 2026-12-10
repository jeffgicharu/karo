package com.jeffgicharu.karo.ledger.billing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StatementDetailsTest {

    @Test
    void writesEachLineTheWayAFamilyReadsIt() {
        assertThat(Statements.details("INVOICE", "INV-000003 Term 1 2027 fees"))
                .isEqualTo("Term 1 2027 fees · INV-000003");
        assertThat(Statements.details("INVOICE", "INV-000007 Trip to Hell's Gate"))
                .isEqualTo("Trip to Hell's Gate · INV-000007");
        assertThat(Statements.details("ALLOCATION", "Payment QK7ABC1234 applied to MA-2024-0031"))
                .isEqualTo("Payment QK7ABC1234");
        assertThat(Statements.details("REVERSAL", "Reversal of allocation to MA-2024-0031: Paid for the wrong child"))
                .isEqualTo("Payment taken back: Paid for the wrong child");
        assertThat(Statements.details("CREDIT", "Bursary: County bursary")).isEqualTo("Bursary: County bursary");
    }
}
