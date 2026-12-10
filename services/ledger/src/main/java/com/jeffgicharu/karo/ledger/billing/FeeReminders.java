package com.jeffgicharu.karo.ledger.billing;

import com.jeffgicharu.karo.ledger.application.AccountEvents;
import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import com.jeffgicharu.karo.ledger.reports.Reports;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reminds families of outstanding balances, on a bursar's request. One reminder per student who owes at
 * least the chosen amount and has a guardian on record; the notify service decides when each message may go
 * out. A school can send one round of reminders a day, so families are never flooded.
 */
@Service
public class FeeReminders {

    static final Duration MINIMUM_GAP = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final AccountEvents events;
    private final Clock clock;
    private final AuditTrail audit;

    public FeeReminders(JdbcClient jdbc, AccountEvents events, Clock clock, AuditTrail audit) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
        this.audit = audit;
    }

    /**
     * @throws SetupRuleException if the school already sent reminders in the last 24 hours
     */
    @Transactional
    public ReminderRun remind(UUID schoolId, long minimumBalanceMinor, String requestedBy) {
        if (minimumBalanceMinor <= 0) {
            throw new SetupRuleException("The minimum balance must be more than zero");
        }
        // Serialise concurrent requests for the same school, so two clicks cannot both pass the check below.
        jdbc.sql("select id from school where id = :school for update")
                .param("school", schoolId)
                .query(UUID.class)
                .single();
        Instant now = clock.instant();
        var last = jdbc.sql("select max(requested_at) from reminder_run where school_id = :school")
                .param("school", schoolId)
                .query(java.sql.Timestamp.class)
                .optional()
                .map(java.sql.Timestamp::toInstant);
        if (last.isPresent() && last.get().isAfter(now.minus(MINIMUM_GAP))) {
            throw new SetupRuleException("Reminders were already sent in the last 24 hours. Next possible: "
                    + last.get().plus(MINIMUM_GAP));
        }
        // Only fees past their due date: next term's fees invoiced ahead are not something to chase yet.
        List<UUID> students = jdbc.sql("""
                        select id from (
                            select s.id, s.admission_number, """ + Reports.OVERDUE + """
                            from student s
                            join ledger_account a on a.student_id = s.id
                            where s.school_id = :school and s.status = 'ACTIVE'
                              and exists (select 1 from student_guardian sg where sg.student_id = s.id)) x
                        where overdue_minor >= :minimum
                        order by admission_number
                        """)
                .param("school", schoolId)
                .param("minimum", minimumBalanceMinor)
                .param("today", LocalDate.now(clock.withZone(Reports.NAIROBI)))
                .query(UUID.class)
                .list();
        UUID runId = UUID.randomUUID();
        jdbc.sql("""
                        insert into reminder_run (id, school_id, minimum_balance_minor, students, requested_by,
                                                  requested_at)
                        values (:id, :school, :minimum, :students, :by, :at)
                        """)
                .param("id", runId)
                .param("school", schoolId)
                .param("minimum", minimumBalanceMinor)
                .param("students", students.size())
                .param("by", requestedBy)
                .param("at", java.sql.Timestamp.from(now))
                .update();
        students.forEach(student -> events.feeReminderRequested(schoolId, runId, student));
        audit.record(
                schoolId,
                AuditAction.REMINDERS_REQUESTED,
                "REMINDER_RUN",
                runId,
                "Reminders to the families of " + students.size() + (students.size() == 1 ? " student" : " students")
                        + " with at least " + AuditTrail.kes(minimumBalanceMinor) + " overdue",
                null,
                requestedBy);
        return new ReminderRun(runId, students.size(), now);
    }

    /** When the school last sent reminders, and when it may send the next round. */
    @Transactional(readOnly = true)
    public ReminderStatus status(UUID schoolId) {
        Instant now = clock.instant();
        var last = jdbc.sql("select max(requested_at) from reminder_run where school_id = :school")
                .param("school", schoolId)
                .query(java.sql.Timestamp.class)
                .optional()
                .map(java.sql.Timestamp::toInstant)
                .orElse(null);
        Instant next = last == null ? now : last.plus(MINIMUM_GAP);
        return new ReminderStatus(last, next.isBefore(now) ? now : next, last == null || !next.isAfter(now));
    }

    public record ReminderRun(UUID id, int students, Instant requestedAt) {}

    public record ReminderStatus(Instant lastRequestedAt, Instant nextAllowedAt, boolean canSendNow) {}
}
