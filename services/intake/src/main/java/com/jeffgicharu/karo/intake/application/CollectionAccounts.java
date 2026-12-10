package com.jeffgicharu.karo.intake.application;

/** Which accounts belong to the caller's school. The ledger owns that knowledge. */
public interface CollectionAccounts {

    /** Whether the account is one of the caller's school's bank accounts, asked on the caller's behalf. */
    boolean isBankAccountOf(String accountNumber, String callerToken);
}
