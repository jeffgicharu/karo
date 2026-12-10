package com.jeffgicharu.karo.ledger.adapter.out.messaging;

import com.jeffgicharu.karo.events.AllocationReversed;
import com.jeffgicharu.karo.events.FeeReminderRequested;
import com.jeffgicharu.karo.events.GuardianContact;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.ledger.application.AccountEvents;
import com.jeffgicharu.karo.ledger.config.KaroClock;
import com.jeffgicharu.karo.messaging.Outbox;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes account events to the outbox, with everything a message to the family needs: names, amounts, the
 * balance after the change, and the guardians to tell. Events are keyed by student. History being replayed
 * (see {@link KaroClock}) is not announced: families are told about what happens now, not last term.
 */
@Component
class OutboxAccountEvents implements AccountEvents {

    private final Outbox outbox;
    private final JdbcClient jdbc;
    private final java.time.Clock clock;

    OutboxAccountEvents(Outbox outbox, JdbcClient jdbc, java.time.Clock clock) {
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentAllocated(UUID schoolId, UUID allocationId) {
        if (KaroClock.replaying()) {
            return;
        }
        var event = jdbc.sql(ALLOCATION_SELECT)
                .param("school", schoolId)
                .param("id", allocationId)
                .query((rs, n) -> {
                    UUID student = rs.getObject("student_id", UUID.class);
                    return new PaymentAllocated(
                            allocationId,
                            rs.getObject("payment_id", UUID.class),
                            schoolId,
                            rs.getString("school_name"),
                            student,
                            rs.getString("admission_number"),
                            rs.getString("full_name"),
                            rs.getLong("amount_minor"),
                            rs.getString("currency"),
                            rs.getLong("balance_minor"),
                            rs.getString("receipt_number"),
                            PaymentChannel.valueOf(rs.getString("channel")),
                            rs.getString("external_reference"),
                            rs.getTimestamp("paid_at").toInstant(),
                            rs.getTimestamp("decided_at").toInstant(),
                            guardians(student));
                })
                .single();
        outbox.append(
                Topics.STUDENT_ACCOUNTS,
                event.studentId().toString(),
                PaymentAllocated.TYPE,
                PaymentAllocated.VERSION,
                event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void allocationReversed(UUID schoolId, UUID allocationId) {
        if (KaroClock.replaying()) {
            return;
        }
        var event = jdbc.sql(ALLOCATION_SELECT)
                .param("school", schoolId)
                .param("id", allocationId)
                .query((rs, n) -> {
                    UUID student = rs.getObject("student_id", UUID.class);
                    return new AllocationReversed(
                            allocationId,
                            rs.getObject("payment_id", UUID.class),
                            schoolId,
                            rs.getString("school_name"),
                            student,
                            rs.getString("admission_number"),
                            rs.getString("full_name"),
                            rs.getLong("amount_minor"),
                            rs.getString("currency"),
                            rs.getLong("balance_minor"),
                            rs.getString("receipt_number"),
                            rs.getTimestamp("reversed_at") == null
                                    ? Instant.now()
                                    : rs.getTimestamp("reversed_at").toInstant(),
                            guardians(student));
                })
                .single();
        outbox.append(
                Topics.STUDENT_ACCOUNTS,
                event.studentId().toString(),
                AllocationReversed.TYPE,
                AllocationReversed.VERSION,
                event);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void feeReminderRequested(UUID schoolId, UUID reminderRunId, UUID studentId) {
        if (KaroClock.replaying()) {
            return;
        }
        var event = jdbc.sql("""
                        select sc.name as school_name, s.admission_number, s.full_name,
                               """ + com.jeffgicharu.karo.ledger.reports.Reports.OVERDUE + """
                               , (select ca.account_number from collection_account ca
                                where ca.school_id = sc.id and ca.channel = 'MPESA_PAYBILL'
                                order by ca.created_at limit 1) as paybill,
                               r.requested_at
                        from student s
                        join school sc on sc.id = s.school_id
                        join ledger_account a on a.student_id = s.id
                        join reminder_run r on r.id = :run and r.school_id = s.school_id
                        where s.id = :student and s.school_id = :school
                        """)
                .param("school", schoolId)
                .param("student", studentId)
                .param("run", reminderRunId)
                .param(
                        "today",
                        java.time.LocalDate.now(clock.withZone(com.jeffgicharu.karo.ledger.reports.Reports.NAIROBI)))
                .query((rs, n) -> new FeeReminderRequested(
                        reminderRunId,
                        schoolId,
                        rs.getString("school_name"),
                        studentId,
                        rs.getString("admission_number"),
                        rs.getString("full_name"),
                        rs.getLong("overdue_minor"),
                        "KES",
                        rs.getString("paybill"),
                        rs.getString("admission_number"),
                        rs.getTimestamp("requested_at").toInstant(),
                        guardians(studentId)))
                .single();
        outbox.append(
                Topics.STUDENT_ACCOUNTS,
                studentId.toString(),
                FeeReminderRequested.TYPE,
                FeeReminderRequested.VERSION,
                event);
    }

    private List<GuardianContact> guardians(UUID studentId) {
        return jdbc.sql("""
                        select g.full_name, g.phone, g.sms_language
                        from student_guardian sg join guardian g on g.id = sg.guardian_id
                        where sg.student_id = :student
                        order by sg.is_primary desc, g.full_name
                        """)
                .param("student", studentId)
                .query((rs, n) -> new GuardianContact(
                        rs.getString("full_name"), rs.getString("phone"), rs.getString("sms_language")))
                .list();
    }

    private static final String ALLOCATION_SELECT = """
            select pa.payment_id, pa.student_id, pa.amount_minor, pa.receipt_number, pa.decided_at,
                   pa.reversed_at, sc.name as school_name, s.admission_number, s.full_name, a.balance_minor,
                   p.currency, p.channel, p.external_reference, p.paid_at
            from payment_allocation pa
            join school sc on sc.id = pa.school_id
            join student s on s.id = pa.student_id
            join ledger_account a on a.student_id = s.id
            join payment p on p.id = pa.payment_id
            where pa.id = :id and pa.school_id = :school
            """;
}
