package com.jeffgicharu.karo.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A school asked for its families to be reminded of overdue fees. One event per student.
 *
 * @param reminderRunId the bursar's request this reminder belongs to
 * @param balanceMinor what the student had overdue when the reminder was requested: fees past their due date,
 *     not fees invoiced ahead
 * @param paybill the M-Pesa paybill parents should pay into; may be null if the school has none
 * @param accountReference what parents should type as the account: the student's admission number
 */
public record FeeReminderRequested(
        UUID reminderRunId,
        UUID schoolId,
        String schoolName,
        UUID studentId,
        String admissionNumber,
        String studentName,
        long balanceMinor,
        String currency,
        String paybill,
        String accountReference,
        Instant requestedAt,
        List<GuardianContact> guardians) {

    public static final String TYPE = "FeeReminderRequested";
    public static final int VERSION = 1;
}
