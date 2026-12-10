package com.jeffgicharu.karo.ledger.domain.accounting;

/** The accounting class of a ledger account, which decides its normal balance. */
public enum AccountKind {
    ASSET,
    LIABILITY,
    INCOME,
    EXPENSE;

    /** Whether a debit increases this kind of account. */
    public boolean isDebitNormal() {
        return this == ASSET || this == EXPENSE;
    }
}
