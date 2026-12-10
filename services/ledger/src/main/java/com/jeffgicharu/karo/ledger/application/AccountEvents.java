package com.jeffgicharu.karo.ledger.application;

import java.util.UUID;

/**
 * Announces changes to a student's account that the family should hear about. Called inside the
 * transaction that made the change, so the announcement is made exactly when the change commits.
 */
public interface AccountEvents {

    void paymentAllocated(UUID schoolId, UUID allocationId);

    void allocationReversed(UUID schoolId, UUID allocationId);

    void feeReminderRequested(UUID schoolId, UUID reminderRunId, UUID studentId);
}
