package com.jeffgicharu.karo.ledger.adapter.in.graphql;

import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditLog;
import com.jeffgicharu.karo.ledger.billing.Statements;
import com.jeffgicharu.karo.ledger.reports.Reports;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.security.KaroPrincipal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;

/** The dashboard's reads. Every query is limited to the caller's own school. */
@Controller
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
class StaffQueries {

    static final int MAX_PAGE_SIZE = 100;

    private final Reports reports;
    private final ReviewQueue queue;
    private final StudentDirectory directory;
    private final Statements statements;
    private final AuditLog audit;
    private final com.jeffgicharu.karo.ledger.billing.FeeReminders reminders;

    StaffQueries(
            Reports reports,
            ReviewQueue queue,
            StudentDirectory directory,
            Statements statements,
            AuditLog audit,
            com.jeffgicharu.karo.ledger.billing.FeeReminders reminders) {
        this.reminders = reminders;
        this.reports = reports;
        this.queue = queue;
        this.directory = directory;
        this.statements = statements;
        this.audit = audit;
    }

    @QueryMapping
    Overview overview(@AuthenticationPrincipal KaroPrincipal caller) {
        UUID school = caller.requireSchool();
        var arrears = reports.arrears(school, null, null, 0, 1);
        return new Overview(
                reports.collectionsOn(school, reports.today()),
                reports.termSummary(school, null).orElse(null),
                reports.queue(school),
                new ArrearsSummary((int) arrears.total(), arrears.owedMinor()),
                queue.search(school, ReviewQueue.PaymentFilter.NONE, 0, 6).items());
    }

    @QueryMapping
    ReviewQueue.QueuePage reviewQueue(
            @AuthenticationPrincipal KaroPrincipal caller, @Argument int page, @Argument int size) {
        return queue.queue(caller.requireSchool(), page(page), size(size));
    }

    @QueryMapping
    ReviewQueue.PaymentPage payments(
            @AuthenticationPrincipal KaroPrincipal caller,
            @Argument PaymentFilterInput filter,
            @Argument int page,
            @Argument int size) {
        var criteria = filter == null
                ? ReviewQueue.PaymentFilter.NONE
                : new ReviewQueue.PaymentFilter(
                        filter.status(), filter.channel(), filter.from(), filter.to(), filter.search());
        return queue.search(caller.requireSchool(), criteria, page(page), size(size));
    }

    @QueryMapping
    ReviewQueue.PaymentDetail payment(@AuthenticationPrincipal KaroPrincipal caller, @Argument UUID id) {
        try {
            return queue.payment(caller.requireSchool(), id);
        } catch (NotFoundException e) {
            return null;
        }
    }

    @QueryMapping
    Reports.StudentPage students(
            @AuthenticationPrincipal KaroPrincipal caller,
            @Argument String search,
            @Argument UUID classId,
            @Argument int page,
            @Argument int size) {
        return reports.students(caller.requireSchool(), search, classId, page(page), size(size));
    }

    @QueryMapping
    StudentDetail student(@AuthenticationPrincipal KaroPrincipal caller, @Argument UUID id) {
        UUID school = caller.requireSchool();
        return reports.student(school, id)
                .map(student -> new StudentDetail(
                        student,
                        directory.guardiansOf(school, id),
                        statements.forStudent(school, id).lines(),
                        reports.receipts(school, id)))
                .orElse(null);
    }

    @QueryMapping
    List<Reports.SchoolClassRow> classes(@AuthenticationPrincipal KaroPrincipal caller) {
        return reports.classes(caller.requireSchool());
    }

    @QueryMapping
    List<Reports.Term> terms(@AuthenticationPrincipal KaroPrincipal caller) {
        return reports.terms(caller.requireSchool());
    }

    @QueryMapping
    Reports.ArrearsPage arrears(
            @AuthenticationPrincipal KaroPrincipal caller,
            @Argument UUID classId,
            @Argument Long minimumBalanceMinor,
            @Argument int page,
            @Argument int size) {
        return reports.arrears(caller.requireSchool(), classId, minimumBalanceMinor, page(page), size(size));
    }

    @QueryMapping
    List<Reports.AgeingBucket> arrearsAgeing(@AuthenticationPrincipal KaroPrincipal caller) {
        return reports.arrearsAgeing(caller.requireSchool());
    }

    @QueryMapping
    Reports.TermSummary termSummary(@AuthenticationPrincipal KaroPrincipal caller, @Argument UUID termId) {
        return reports.termSummary(caller.requireSchool(), termId).orElse(null);
    }

    @QueryMapping
    List<Reports.DayCollection> dailyCollections(
            @AuthenticationPrincipal KaroPrincipal caller, @Argument LocalDate from, @Argument LocalDate to) {
        return reports.dailyCollections(caller.requireSchool(), from, to);
    }

    @QueryMapping
    Reports.MatchingStatistics matchingStatistics(
            @AuthenticationPrincipal KaroPrincipal caller, @Argument LocalDate from, @Argument LocalDate to) {
        return reports.matching(caller.requireSchool(), from, to);
    }

    @QueryMapping
    AuditLog.Page auditLog(
            @AuthenticationPrincipal KaroPrincipal caller,
            @Argument AuditFilterInput filter,
            @Argument int page,
            @Argument int size) {
        AuditLog.Filter criteria = AuditLog.Filter.NONE;
        if (filter != null) {
            AuditAction action = null;
            if (filter.action() != null && !filter.action().isBlank()) {
                try {
                    action = AuditAction.valueOf(filter.action());
                } catch (IllegalArgumentException e) {
                    throw new SetupRuleException("Unknown audit action " + filter.action());
                }
            }
            criteria = new AuditLog.Filter(action, filter.from(), filter.until(), filter.search());
        }
        return audit.entries(caller.requireSchool(), criteria, page(page), size(size));
    }

    @QueryMapping
    com.jeffgicharu.karo.ledger.billing.FeeReminders.ReminderStatus reminderStatus(
            @AuthenticationPrincipal KaroPrincipal caller) {
        return reminders.status(caller.requireSchool());
    }

    @SchemaMapping(typeName = "AuditEntry", field = "actionLabel")
    String actionLabel(AuditLog.Entry entry) {
        return entry.action().label();
    }

    private static int page(int page) {
        return Math.max(page, 0);
    }

    private static int size(int size) {
        return Math.clamp(size, 1, MAX_PAGE_SIZE);
    }

    record Overview(
            Reports.DayCollection today,
            Reports.TermSummary term,
            Reports.QueueSummary queue,
            ArrearsSummary arrears,
            List<ReviewQueue.PaymentSummary> recentPayments) {}

    record ArrearsSummary(int students, long owedMinor) {}

    record StudentDetail(
            Reports.StudentRow student,
            List<StudentDirectory.GuardianView> guardians,
            List<Statements.Line> statement,
            List<Reports.ReceiptRow> receipts) {}

    record PaymentFilterInput(String status, String channel, LocalDate from, LocalDate to, String search) {}

    record AuditFilterInput(String action, Instant from, Instant until, String search) {}
}
