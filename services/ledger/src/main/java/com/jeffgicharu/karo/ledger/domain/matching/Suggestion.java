package com.jeffgicharu.karo.ledger.domain.matching;

import java.util.List;
import java.util.UUID;

/**
 * A proposed way to apply a payment: to one student, or split across siblings.
 *
 * @param confidence 0 to 1
 * @param evidence the reasons, strongest first, in words a bursar can check
 */
public record Suggestion(List<Share> shares, double confidence, List<String> evidence) {

    public Suggestion {
        shares = List.copyOf(shares);
        evidence = List.copyOf(evidence);
    }

    public boolean isSplit() {
        return shares.size() > 1;
    }

    /** One student's part of a payment. */
    public record Share(UUID studentId, String admissionNumber, String fullName, long amountMinor) {}
}
