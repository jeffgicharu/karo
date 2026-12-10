package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Received payments and the decisions that apply them to students. */
public interface Payments {

    /**
     * Records a payment for a school, unallocated.
     *
     * @return {@code false} if a payment with the same natural key is already recorded
     */
    boolean recordForSchool(UUID schoolId, PaymentReceived payment);

    /** Records a payment into an account no school has registered, for the platform operator to route. */
    boolean recordUnrouted(PaymentReceived payment);

    /** Locks a school's payment for allocation and returns what is left to allocate. */
    Optional<OpenPayment> lockForAllocation(UUID schoolId, UUID paymentId);

    /** Records an allocation and reduces the payment's unallocated amount. */
    void recordAllocation(Allocation allocation);

    /** A payment with money still to apply. */
    record OpenPayment(
            UUID id, UUID schoolId, String channel, String externalReference, long unallocatedMinor, Instant paidAt) {}

    /** One decision to apply part or all of a payment to a student. */
    record Allocation(
            UUID id,
            UUID schoolId,
            UUID paymentId,
            UUID studentId,
            long amountMinor,
            AllocationMethod method,
            BigDecimal confidence,
            String reason,
            String decidedBy,
            UUID journalEntryId,
            String receiptNumber) {}
}
