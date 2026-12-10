package com.jeffgicharu.karo.ledger.domain.accounting;

/**
 * The accounts every school's ledger starts with. Each student also gets a receivable account under
 * {@link #STUDENT_RECEIVABLES}.
 *
 * <p>Money moves in two steps. A receipt debits the collection account (M-Pesa or bank) and credits
 * {@link #UNAPPLIED_RECEIPTS}. An allocation then moves it from unapplied receipts to the student. The
 * unapplied balance is therefore always the total of received money not yet matched to a student.
 */
public enum ChartOfAccounts {
    MPESA_CLEARING("1100", "M-Pesa paybill", AccountKind.ASSET),
    BANK("1110", "Bank", AccountKind.ASSET),
    STUDENT_RECEIVABLES("1200", "Student fee receivables", AccountKind.ASSET),
    UNAPPLIED_RECEIPTS("2100", "Unapplied receipts", AccountKind.LIABILITY),
    FEE_INCOME("4000", "Fee income", AccountKind.INCOME),
    BURSARIES_AND_DISCOUNTS("4900", "Bursaries and discounts", AccountKind.EXPENSE);

    private final String code;
    private final String displayName;
    private final AccountKind kind;

    ChartOfAccounts(String code, String displayName, AccountKind kind) {
        this.code = code;
        this.displayName = displayName;
        this.kind = kind;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }

    public AccountKind kind() {
        return kind;
    }
}
