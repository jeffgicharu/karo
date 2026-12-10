package com.jeffgicharu.karo.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An earlier application of money to a student was undone, usually because it went to the wrong student.
 * The money is back in the school's unapplied receipts.
 *
 * @param receiptNumber the receipt number of the application being undone
 * @param balanceAfterMinor what the student owes after the reversal
 */
public record AllocationReversed(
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
        Instant reversedAt,
        List<GuardianContact> guardians) {

    public static final String TYPE = "AllocationReversed";
    public static final int VERSION = 1;
}
