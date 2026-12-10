package com.jeffgicharu.karo.ledger.domain.accounting;

import static com.jeffgicharu.karo.ledger.domain.accounting.PostingLine.credit;
import static com.jeffgicharu.karo.ledger.domain.accounting.PostingLine.debit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JournalEntryDraftTest {

    static final UUID SCHOOL = UUID.randomUUID();
    static final UUID CASH = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID STUDENT_A = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID STUDENT_B = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    void acceptsAnEntryWhoseDebitsEqualItsCredits() {
        var entry = draft(List.of(debit(CASH, 10_000), credit(STUDENT_A, 6_000), credit(STUDENT_B, 4_000)));

        assertThat(entry.amountMinor()).isEqualTo(10_000);
    }

    @Test
    void rejectsAnEntryThatDoesNotBalance() {
        assertThatThrownBy(() -> draft(List.of(debit(CASH, 10_000), credit(STUDENT_A, 9_999))))
                .isInstanceOf(UnbalancedEntryException.class)
                .hasMessageContaining("differ by 1");
    }

    @Test
    void rejectsAnEntryWithASingleLine() {
        assertThatThrownBy(() -> draft(List.of(debit(CASH, 10_000)))).isInstanceOf(UnbalancedEntryException.class);
    }

    @Test
    void rejectsZeroAndNegativeAmounts() {
        assertThatThrownBy(() -> debit(CASH, 0)).isInstanceOf(UnbalancedEntryException.class);
        assertThatThrownBy(() -> credit(CASH, -5)).isInstanceOf(UnbalancedEntryException.class);
    }

    @Test
    void ordersLinesByAccountSoConcurrentPostingsLockInTheSameOrder() {
        var entry = draft(List.of(credit(STUDENT_B, 4_000), debit(CASH, 10_000), credit(STUDENT_A, 6_000)));

        assertThat(entry.lines()).extracting(PostingLine::ledgerAccountId).containsExactly(CASH, STUDENT_A, STUDENT_B);
    }

    @Test
    void requiresSomeoneToBeAccountableForTheEntry() {
        assertThatThrownBy(() -> new JournalEntryDraft(
                        SCHOOL,
                        EntryType.RECEIPT,
                        "Payment",
                        Instant.now(),
                        " ",
                        null,
                        null,
                        List.of(debit(CASH, 1), credit(STUDENT_A, 1))))
                .isInstanceOf(UnbalancedEntryException.class);
    }

    private static JournalEntryDraft draft(List<PostingLine> lines) {
        return new JournalEntryDraft(
                SCHOOL, EntryType.RECEIPT, "Payment QK7XYZ", Instant.now(), "system:test", null, null, lines);
    }
}
