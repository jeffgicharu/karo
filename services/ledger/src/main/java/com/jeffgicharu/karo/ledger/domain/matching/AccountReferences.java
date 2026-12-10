package com.jeffgicharu.karo.ledger.domain.matching;

import java.util.Locale;

/**
 * Normalises what payers type as the account number. Parents type the same admission number many ways:
 * "adm 4521", "ADM-4521", "Adm/4521". Case, spaces and punctuation carry no meaning, so they are dropped
 * before comparing.
 *
 * <p>The database computes the same key for each student's admission number (see the {@code
 * admission_key} column), so the two must stay in step.
 */
public final class AccountReferences {

    private AccountReferences() {}

    /** Upper-case letters and digits only; empty if nothing is left. */
    public static String normalise(String reference) {
        if (reference == null) {
            return "";
        }
        return reference.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }
}
