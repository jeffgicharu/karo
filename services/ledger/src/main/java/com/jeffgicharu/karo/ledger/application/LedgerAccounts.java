package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import java.util.UUID;

/** The accounts in each school's ledger. */
public interface LedgerAccounts {

    /** Opens the standard chart of accounts for a new school. */
    void openSchoolAccounts(UUID schoolId);

    /** Opens a student's receivable account and returns its ID. */
    UUID openStudentAccount(UUID schoolId, UUID studentId, String studentName);

    /** The ID of one of the school's standard accounts. */
    UUID idOf(UUID schoolId, ChartOfAccounts account);

    /** The current debit-positive balance of an account, in minor units. */
    long balanceOf(UUID schoolId, UUID ledgerAccountId);
}
