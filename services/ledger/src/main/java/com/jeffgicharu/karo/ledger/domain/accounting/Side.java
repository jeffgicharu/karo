package com.jeffgicharu.karo.ledger.domain.accounting;

/** Which side of an account a journal line is posted to. */
public enum Side {
    DEBIT,
    CREDIT;

    /** The line's effect on a debit-positive balance. */
    public long signed(long amountMinor) {
        return this == DEBIT ? amountMinor : -amountMinor;
    }
}
