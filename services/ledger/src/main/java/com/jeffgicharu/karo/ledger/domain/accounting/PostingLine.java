package com.jeffgicharu.karo.ledger.domain.accounting;

import java.util.Objects;
import java.util.UUID;

/** One side of a journal entry: an amount debited or credited to one ledger account. */
public record PostingLine(UUID ledgerAccountId, Side side, long amountMinor) {

    public PostingLine {
        Objects.requireNonNull(ledgerAccountId, "ledgerAccountId");
        Objects.requireNonNull(side, "side");
        if (amountMinor <= 0) {
            throw new UnbalancedEntryException("Line amounts must be positive, got " + amountMinor);
        }
    }

    public static PostingLine debit(UUID ledgerAccountId, long amountMinor) {
        return new PostingLine(ledgerAccountId, Side.DEBIT, amountMinor);
    }

    public static PostingLine credit(UUID ledgerAccountId, long amountMinor) {
        return new PostingLine(ledgerAccountId, Side.CREDIT, amountMinor);
    }
}
