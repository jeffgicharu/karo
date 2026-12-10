package com.jeffgicharu.karo.ledger.domain.payment;

/** How the decision to apply a payment to a student was made. */
public enum AllocationMethod {
    /** The payer's reference is the student's admission number. */
    EXACT_REFERENCE,
    /** Matched by a fuzzy rule with enough confidence to apply automatically. */
    RULE,
    /** A bursar chose the student. */
    MANUAL,
    /** A bursar approved a suggestion from the AI assistant. */
    AI_ASSISTED
}
