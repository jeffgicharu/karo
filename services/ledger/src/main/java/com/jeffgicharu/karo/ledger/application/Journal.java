package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import java.util.UUID;

/** The append-only journal. Posting updates the balances of every account the entry touches. */
public interface Journal {

    /**
     * Posts a balanced entry in the current transaction.
     *
     * @return the new entry's ID
     * @throws IllegalArgumentException if any line names an account outside the entry's school
     */
    UUID post(JournalEntryDraft entry);
}
