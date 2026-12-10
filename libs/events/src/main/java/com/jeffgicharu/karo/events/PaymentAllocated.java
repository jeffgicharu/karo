package com.jeffgicharu.karo.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Money was applied to a student's fee account, automatically or by a bursar. Carries what a receipt needs,
 * so the notify service never has to call back into the ledger.
 *
 * @param receiptNumber the school's gap-free receipt number for this application, for example
 *     {@code RCT-000123}
 * @param balanceAfterMinor what the student owes after this payment; negative when the account is in credit
 * @param externalReference the payment's provider reference, for example the M-Pesa transaction ID
 * @param guardians who to tell; may be empty when the student has no guardian on record
 */
public record PaymentAllocated(
        UUID allocationId,
        UUID paymentId,
        UUID schoolId,
        String schoolName,
        UUID studentId,
        String admissionNumber,
        String studentName,
        long amountMinor,
        String currency,
        long balanceAfterMinor,
        String receiptNumber,
        PaymentChannel channel,
        String externalReference,
        Instant paidAt,
        Instant allocatedAt,
        List<GuardianContact> guardians) {

    public static final String TYPE = "PaymentAllocated";
    public static final int VERSION = 1;
}
