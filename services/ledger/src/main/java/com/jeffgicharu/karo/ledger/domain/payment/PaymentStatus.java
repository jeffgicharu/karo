package com.jeffgicharu.karo.ledger.domain.payment;

/** How far a received payment has been applied to students. */
public enum PaymentStatus {
    /** Fully applied to one or more students. */
    MATCHED,
    /** Partly applied; the rest waits in the review queue. */
    PARTIALLY_ALLOCATED,
    /** Received by the school but not applied to anyone yet; waits in the review queue. */
    UNMATCHED,
    /** Paid into an account that no school has registered; needs the platform operator. */
    UNROUTED
}
