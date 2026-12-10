package com.jeffgicharu.karo.ledger.domain.accounting;

/** Why a journal entry was posted. */
public enum EntryType {
    /** Money arrived in one of the school's collection accounts, not yet applied to a student. */
    RECEIPT,
    /** Received money applied to a student's account. */
    ALLOCATION,
    /** Fees charged to a student. */
    INVOICE,
    /** A discount, bursary or other reduction of what a student owes. */
    CREDIT,
    /** The exact opposite of an earlier entry, which stays in the ledger unchanged. */
    REVERSAL
}
