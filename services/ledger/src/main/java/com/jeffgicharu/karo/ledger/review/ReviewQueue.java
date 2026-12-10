package com.jeffgicharu.karo.ledger.review;

import com.jeffgicharu.karo.ledger.application.AccountEvents;
import com.jeffgicharu.karo.ledger.application.AllocationRejectedException;
import com.jeffgicharu.karo.ledger.application.Journal;
import com.jeffgicharu.karo.ledger.application.LedgerAccounts;
import com.jeffgicharu.karo.ledger.application.PaymentAllocator;
import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.EntryType;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * The bursar's queue of payments that were not applied automatically, and every decision they can make on
 * one: apply it (to one student or split between several), dismiss a suggestion, flag it for refund, or
 * reverse an earlier allocation. Each decision records who made it and why.
 */
@Service
public class ReviewQueue {

    private final JdbcClient jdbc;
    private final PaymentSuggestions suggestions;
    private final PaymentAllocator allocator;
    private final Students students;
    private final LedgerAccounts accounts;
    private final Journal journal;
    private final JsonMapper json;
    private final AccountEvents events;
    private final AuditTrail audit;
    private final Clock clock;

    public ReviewQueue(
            JdbcClient jdbc,
            PaymentSuggestions suggestions,
            PaymentAllocator allocator,
            Students students,
            LedgerAccounts accounts,
            Journal journal,
            JsonMapper json,
            AccountEvents events,
            AuditTrail audit,
            Clock clock) {
        this.clock = clock;
        this.jdbc = jdbc;
        this.suggestions = suggestions;
        this.allocator = allocator;
        this.students = students;
        this.accounts = accounts;
        this.journal = journal;
        this.json = json;
        this.events = events;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public QueuePage queue(UUID schoolId, int page, int size) {
        List<PaymentSummary> items = jdbc
                .sql(PAYMENT_SELECT + """
                                 where school_id = :school and status in ('UNMATCHED', 'PARTIALLY_ALLOCATED')
                                 order by paid_at desc, id
                                 limit :size offset :offset
                                """)
                .param("school", schoolId)
                .param("size", size)
                .param("offset", page * size)
                .query((rs, n) -> summary(rs))
                .list()
                .stream()
                .map(p -> p.withSuggestions(suggestions.active(schoolId, p.id())))
                .toList();
        long total = jdbc.sql(
                        "select count(*) from payment where school_id = :school and status in ('UNMATCHED', 'PARTIALLY_ALLOCATED')")
                .param("school", schoolId)
                .query(Long.class)
                .single();
        long waitingMinor =
                jdbc.sql("""
                        select coalesce(sum(unallocated_minor), 0) from payment
                        where school_id = :school and status in ('UNMATCHED', 'PARTIALLY_ALLOCATED')
                        """).param("school", schoolId).query(Long.class).single();
        return new QueuePage(items, page, size, total, waitingMinor);
    }

    /**
     * Every payment the school received, newest first, filtered. Dates are Nairobi days, {@code to} inclusive;
     * {@code search} matches the provider reference, what the payer typed, or the payer's name.
     */
    @Transactional(readOnly = true)
    public PaymentPage search(UUID schoolId, PaymentFilter filter, int page, int size) {
        var where = new StringBuilder(" where school_id = :school");
        var params = new java.util.HashMap<String, Object>();
        params.put("school", schoolId);
        if (filter.status() != null && !filter.status().isBlank()) {
            where.append(" and status = :status");
            params.put("status", filter.status());
        }
        if (filter.channel() != null && !filter.channel().isBlank()) {
            where.append(" and channel = :channel");
            params.put("channel", filter.channel());
        }
        if (filter.from() != null) {
            where.append(" and paid_at >= :from");
            params.put(
                    "from",
                    java.sql.Timestamp.from(filter.from().atStartOfDay(NAIROBI).toInstant()));
        }
        if (filter.to() != null) {
            where.append(" and paid_at < :until");
            params.put(
                    "until",
                    java.sql.Timestamp.from(
                            filter.to().plusDays(1).atStartOfDay(NAIROBI).toInstant()));
        }
        if (filter.search() != null && !filter.search().isBlank()) {
            where.append(" and (external_reference ilike :search or account_reference ilike :search"
                    + " or payer_name ilike :search or narrative ilike :search)");
            params.put(
                    "search",
                    "%"
                            + filter.search()
                                    .trim()
                                    .replace("\\", "\\\\")
                                    .replace("%", "\\%")
                                    .replace("_", "\\_") + "%");
        }
        long total = jdbc.sql("select count(*) from payment" + where)
                .params(params)
                .query(Long.class)
                .single();
        long receivedMinor = jdbc.sql("select coalesce(sum(amount_minor), 0) from payment" + where)
                .params(params)
                .query(Long.class)
                .single();
        params.put("size", size);
        params.put("offset", (long) page * size);
        List<PaymentSummary> items = jdbc.sql(
                        PAYMENT_SELECT + where + " order by paid_at desc, id limit :size offset :offset")
                .params(params)
                .query((rs, n) -> summary(rs))
                .list();
        return new PaymentPage(items, page, size, total, receivedMinor);
    }

    private static final java.time.ZoneId NAIROBI = java.time.ZoneId.of("Africa/Nairobi");

    /** Every filter is optional. */
    public record PaymentFilter(
            String status, String channel, java.time.LocalDate from, java.time.LocalDate to, String search) {
        public static final PaymentFilter NONE = new PaymentFilter(null, null, null, null, null);
    }

    /** @param receivedMinor the total of every payment matching the filter, not just this page */
    public record PaymentPage(List<PaymentSummary> items, int page, int size, long total, long receivedMinor) {}

    @Transactional(readOnly = true)
    public PaymentDetail payment(UUID schoolId, UUID paymentId) {
        PaymentSummary summary = jdbc.sql(PAYMENT_SELECT + " where school_id = :school and id = :id")
                .param("school", schoolId)
                .param("id", paymentId)
                .query((rs, n) -> summary(rs))
                .optional()
                .orElseThrow(() -> new NotFoundException("Payment"))
                .withSuggestions(suggestions.active(schoolId, paymentId));
        List<AllocationView> allocations = jdbc.sql("""
                        select a.id, a.student_id, s.admission_number, s.full_name, a.amount_minor, a.method, a.confidence,
                               a.reason, a.decided_by, a.decided_at, a.reversed_at, a.receipt_number,
                               """ + DECIDED_BY_NAME + """
                        from payment_allocation a join student s on s.id = a.student_id
                        where a.school_id = :school and a.payment_id = :payment
                        order by a.decided_at
                        """)
                .param("school", schoolId)
                .param("payment", paymentId)
                .query((rs, n) -> new AllocationView(
                        rs.getObject("id", UUID.class),
                        rs.getObject("student_id", UUID.class),
                        rs.getString("admission_number"),
                        rs.getString("full_name"),
                        rs.getLong("amount_minor"),
                        rs.getString("method"),
                        rs.getBigDecimal("confidence") == null
                                ? null
                                : rs.getBigDecimal("confidence").doubleValue(),
                        rs.getString("reason"),
                        rs.getString("decided_by"),
                        name(rs.getString("decided_by"), rs.getString("decided_by_name")),
                        rs.getTimestamp("decided_at").toInstant(),
                        rs.getTimestamp("reversed_at") == null
                                ? null
                                : rs.getTimestamp("reversed_at").toInstant(),
                        rs.getString("receipt_number")))
                .list();
        List<DecisionView> decisions = jdbc.sql("""
                        select a.action, a.reason, a.decided_by, a.decided_at,
                               """ + DECIDED_BY_NAME + """
                        from payment_decision a
                        where a.school_id = :school and a.payment_id = :payment order by a.decided_at
                        """)
                .param("school", schoolId)
                .param("payment", paymentId)
                .query((rs, n) -> new DecisionView(
                        rs.getString("action"),
                        rs.getString("reason"),
                        rs.getString("decided_by"),
                        name(rs.getString("decided_by"), rs.getString("decided_by_name")),
                        rs.getTimestamp("decided_at").toInstant()))
                .list();
        return new PaymentDetail(
                summary,
                allocations,
                decisions,
                earlierTwin(schoolId, paymentId),
                payerIsGuardian(schoolId, paymentId));
    }

    /**
     * The payment this one may repeat: the same amount from the same payer (by phone, or by name when the bank
     * gives no phone) in the day before it. Parents sometimes pay twice when the first M-Pesa message is slow.
     */
    private DuplicateHint earlierTwin(UUID schoolId, UUID paymentId) {
        return jdbc.sql("""
                        select o.id, o.external_reference, o.paid_at,
                               extract(epoch from p.paid_at - o.paid_at) / 60 as minutes
                        from payment p
                        join payment o on o.school_id = p.school_id and o.id <> p.id
                             and o.amount_minor = p.amount_minor
                             and o.paid_at <= p.paid_at and o.paid_at > p.paid_at - interval '1 day'
                             and (o.payer_phone_hash = p.payer_phone_hash
                                  or (p.payer_phone_hash is null and o.payer_name = p.payer_name))
                        where p.id = :payment and p.school_id = :school
                        order by o.paid_at desc, o.id
                        limit 1
                        """)
                .param("payment", paymentId)
                .param("school", schoolId)
                .query((rs, n) -> new DuplicateHint(
                        rs.getObject("id", UUID.class),
                        rs.getString("external_reference"),
                        rs.getTimestamp("paid_at").toInstant(),
                        (int) Math.round(rs.getDouble("minutes"))))
                .optional()
                .orElse(null);
    }

    /** Whether the payer's number belongs to one of the school's guardians; null when the payment carries none. */
    private Boolean payerIsGuardian(UUID schoolId, UUID paymentId) {
        return jdbc.sql("""
                        select case when p.payer_phone_hash is null then null
                                    else exists (select 1 from guardian g where g.school_id = p.school_id
                                                 and g.phone_hash = p.payer_phone_hash) end
                        from payment p where p.id = :payment and p.school_id = :school
                        """)
                .param("payment", paymentId)
                .param("school", schoolId)
                .query(Boolean.class)
                .optional()
                .orElse(null);
    }

    /**
     * Applies a payment as the bursar decides: to one student, or split. With {@code suggestionId}, the
     * decision is recorded as accepting that suggestion.
     */
    @Transactional
    public void allocate(
            UUID schoolId, UUID paymentId, List<Share> shares, String reason, UUID suggestionId, String decidedBy) {
        if (shares.isEmpty()) {
            throw new AllocationRejectedException("Choose at least one student");
        }
        AllocationMethod method = AllocationMethod.MANUAL;
        BigDecimal confidence = null;
        if (suggestionId != null) {
            var suggestion = suggestions
                    .find(schoolId, paymentId, suggestionId)
                    .orElseThrow(() -> new NotFoundException("Suggestion"));
            method = suggestion.source() == PaymentSuggestions.Source.AI
                    ? AllocationMethod.AI_ASSISTED
                    : AllocationMethod.MANUAL;
            confidence = BigDecimal.valueOf(suggestion.confidence()).setScale(3, RoundingMode.HALF_UP);
        }
        for (Share share : shares) {
            allocator.allocate(new PaymentAllocator.AllocationRequest(
                    schoolId,
                    paymentId,
                    share.studentId(),
                    share.amountMinor(),
                    method,
                    confidence,
                    reason,
                    decidedBy));
        }
    }

    /**
     * Flags the unapplied part of a payment for the school to refund outside Karo. The money stays in
     * unapplied receipts until the refund shows up in the school's own books.
     */
    @Transactional
    public void requestRefund(UUID schoolId, UUID paymentId, String reason, String decidedBy) {
        int updated =
                jdbc.sql("""
                        update payment set status = 'REFUND_REQUESTED'
                        where id = :id and school_id = :school and status in ('UNMATCHED', 'PARTIALLY_ALLOCATED')
                        """).param("id", paymentId).param("school", schoolId).update();
        if (updated != 1) {
            throw new AllocationRejectedException("Only a payment with money left to apply can be flagged for refund");
        }
        decide(schoolId, paymentId, "REFUND_REQUESTED", reason, decidedBy, null);
        var payment = jdbc.sql("select external_reference, unallocated_minor from payment where id = :id")
                .param("id", paymentId)
                .query((rs, n) -> AuditTrail.kes(rs.getLong("unallocated_minor")) + " of payment "
                        + rs.getString("external_reference"))
                .single();
        audit.record(
                schoolId,
                AuditAction.REFUND_REQUESTED,
                "PAYMENT",
                paymentId,
                "Refund requested for " + payment + ": " + reason,
                null,
                decidedBy);
    }

    @Transactional
    public void dismissSuggestion(UUID schoolId, UUID paymentId, UUID suggestionId, String reason, String decidedBy) {
        if (!suggestions.dismiss(schoolId, paymentId, suggestionId, decidedBy)) {
            throw new NotFoundException("Suggestion");
        }
        decide(schoolId, paymentId, "SUGGESTION_DISMISSED", reason, decidedBy, Map.of("suggestionId", suggestionId));
        String reference = jdbc.sql("select external_reference from payment where id = :id")
                .param("id", paymentId)
                .query(String.class)
                .single();
        audit.record(
                schoolId,
                AuditAction.SUGGESTION_DISMISSED,
                "PAYMENT",
                paymentId,
                "Suggestion for payment " + reference + " dismissed: " + reason,
                Map.of("suggestionId", suggestionId),
                decidedBy);
    }

    /**
     * Undoes an allocation made in error. The original allocation and its journal entry stay; an opposite
     * entry moves the money back to unapplied receipts and the payment returns to the queue.
     */
    @Transactional
    public void reverseAllocation(UUID schoolId, UUID allocationId, String reason, String decidedBy) {
        var allocation = jdbc.sql("""
                        select payment_id, student_id, amount_minor, journal_entry_id from payment_allocation
                        where id = :id and school_id = :school and reversed_at is null
                        for update
                        """)
                .param("id", allocationId)
                .param("school", schoolId)
                .query((rs, n) -> new Object[] {
                    rs.getObject("payment_id", UUID.class),
                    rs.getObject("student_id", UUID.class),
                    rs.getLong("amount_minor"),
                    rs.getObject("journal_entry_id", UUID.class)
                })
                .optional()
                .orElseThrow(() -> new NotFoundException("Allocation"));
        UUID paymentId = (UUID) allocation[0];
        UUID studentId = (UUID) allocation[1];
        long amount = (long) allocation[2];
        UUID original = (UUID) allocation[3];
        var student = students.findById(schoolId, studentId).orElseThrow(() -> new NotFoundException("Student"));
        UUID reversal = journal.post(new JournalEntryDraft(
                schoolId,
                EntryType.REVERSAL,
                "Reversal of allocation to " + student.admissionNumber() + ": " + reason,
                clock.instant(),
                decidedBy,
                "PAYMENT",
                paymentId,
                List.of(
                        PostingLine.debit(student.receivableAccountId(), amount),
                        PostingLine.credit(accounts.idOf(schoolId, ChartOfAccounts.UNAPPLIED_RECEIPTS), amount))));
        jdbc.sql("update payment_allocation set reversed_at = :at, reversal_entry_id = :entry where id = :id")
                .param("at", java.sql.Timestamp.from(clock.instant()))
                .param("entry", reversal)
                .param("id", allocationId)
                .update();
        jdbc.sql("""
                        update payment set unallocated_minor = unallocated_minor + :amount,
                               status = case when unallocated_minor + :amount = amount_minor then 'UNMATCHED'
                                             else 'PARTIALLY_ALLOCATED' end
                        where id = :id and school_id = :school
                        """)
                .param("amount", amount)
                .param("id", paymentId)
                .param("school", schoolId)
                .update();
        decide(
                schoolId,
                paymentId,
                "ALLOCATION_REVERSED",
                reason,
                decidedBy,
                Map.of("allocationId", allocationId, "reverses", original));
        events.allocationReversed(schoolId, allocationId);
        audit.record(
                schoolId,
                AuditAction.ALLOCATION_REVERSED,
                "PAYMENT",
                paymentId,
                AuditTrail.kes(amount) + " taken back from " + student.fullName() + " (" + student.admissionNumber()
                        + "): " + reason,
                Map.of("allocationId", allocationId),
                decidedBy);
    }

    /**
     * Records that the school has paid back a payment flagged for refund: by reversing it in M-Pesa or from its
     * bank. The money leaves unapplied receipts and the account it arrived in, and the payment is closed.
     *
     * @param reference the M-Pesa reversal's transaction code, or the bank's reference for the transfer
     * @param paidOn the day the money went back
     */
    @Transactional
    public void recordRefund(
            UUID schoolId,
            UUID paymentId,
            String reference,
            java.time.LocalDate paidOn,
            String note,
            String decidedBy) {
        java.time.LocalDate today = java.time.LocalDate.now(clock.withZone(java.time.ZoneId.of("Africa/Nairobi")));
        if (paidOn.isAfter(today)) {
            throw new AllocationRejectedException("A refund cannot be recorded before the day it is paid");
        }
        var payment = jdbc.sql("""
                        select channel, external_reference, unallocated_minor, paid_at from payment
                        where id = :id and school_id = :school and status = 'REFUND_REQUESTED'
                        for update
                        """)
                .param("id", paymentId)
                .param("school", schoolId)
                .query((rs, n) -> new Object[] {
                    rs.getString("channel"),
                    rs.getString("external_reference"),
                    rs.getLong("unallocated_minor"),
                    rs.getTimestamp("paid_at").toInstant()
                })
                .optional()
                .orElseThrow(
                        () -> new AllocationRejectedException("Only a payment flagged for refund can be refunded"));
        String channel = (String) payment[0];
        String code = (String) payment[1];
        long amount = (long) payment[2];
        if (paidOn.isBefore(
                java.time.LocalDate.ofInstant((Instant) payment[3], java.time.ZoneId.of("Africa/Nairobi")))) {
            throw new AllocationRejectedException("A refund cannot be paid before the payment arrived");
        }
        var collection = com.jeffgicharu.karo.ledger.domain.school.CollectionChannel.of(
                        com.jeffgicharu.karo.events.PaymentChannel.valueOf(channel))
                .ledgerAccount();
        boolean mpesa = "MPESA_C2B".equals(channel);
        journal.post(new JournalEntryDraft(
                schoolId,
                EntryType.REFUND,
                "Refund of payment " + code + (mpesa ? ", M-Pesa reversal " : ", bank reference ") + reference,
                clock.instant(),
                decidedBy,
                "PAYMENT",
                paymentId,
                List.of(
                        PostingLine.debit(accounts.idOf(schoolId, ChartOfAccounts.UNAPPLIED_RECEIPTS), amount),
                        PostingLine.credit(accounts.idOf(schoolId, collection), amount))));
        jdbc.sql("""
                        update payment set status = 'REFUNDED', unallocated_minor = 0, refunded_minor = :amount,
                               refunded_on = :paidOn, refund_reference = :reference
                        where id = :id and school_id = :school
                        """)
                .param("amount", amount)
                .param("paidOn", paidOn)
                .param("reference", reference)
                .param("id", paymentId)
                .param("school", schoolId)
                .update();
        String reason = (mpesa ? "Reversed in M-Pesa, " : "Paid back from the bank, reference ")
                + reference
                + (note == null || note.isBlank() ? "" : ". " + note.trim());
        decide(
                schoolId,
                paymentId,
                "REFUND_PAID",
                reason,
                decidedBy,
                Map.of("reference", reference, "paidOn", paidOn.toString(), "amountMinor", amount));
        audit.record(
                schoolId,
                AuditAction.REFUND_PAID,
                "PAYMENT",
                paymentId,
                AuditTrail.kes(amount) + " of payment " + code + " refunded on " + paidOn.format(REFUND_DAY)
                        + (mpesa ? ", M-Pesa reversal " : ", bank reference ") + reference,
                null,
                decidedBy);
    }

    private static final java.time.format.DateTimeFormatter REFUND_DAY =
            java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK);

    private void decide(
            UUID schoolId, UUID paymentId, String action, String reason, String decidedBy, Map<String, ?> details) {
        jdbc.sql("""
                        insert into payment_decision (id, school_id, payment_id, action, reason, decided_by, details,
                                                      decided_at)
                        values (:id, :school, :payment, :action, :reason, :by, cast(:details as jsonb), :at)
                        """)
                .param("id", UUID.randomUUID())
                .param("at", java.sql.Timestamp.from(clock.instant()))
                .param("school", schoolId)
                .param("payment", paymentId)
                .param("action", action)
                .param("reason", reason)
                .param("by", decidedBy)
                .param("details", details == null ? null : json.writeValueAsString(details))
                .update();
    }

    private static final String PAYMENT_SELECT = """
            select id, channel, collection_account, external_reference, account_reference, amount_minor,
                   unallocated_minor, paid_at, payer_name, payer_phone, narrative, status, refunded_minor, refunded_on,
                   refund_reference
            from payment
            """;

    private static PaymentSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PaymentSummary(
                rs.getObject("id", UUID.class),
                rs.getString("channel"),
                rs.getString("collection_account"),
                rs.getString("external_reference"),
                rs.getString("account_reference"),
                rs.getLong("amount_minor"),
                rs.getLong("unallocated_minor"),
                rs.getTimestamp("paid_at").toInstant(),
                rs.getString("payer_name"),
                rs.getString("payer_phone"),
                rs.getString("narrative"),
                rs.getString("status"),
                rs.getLong("refunded_minor"),
                rs.getObject("refunded_on", java.time.LocalDate.class),
                rs.getString("refund_reference"),
                List.of());
    }

    public record Share(UUID studentId, long amountMinor) {}

    public record PaymentSummary(
            UUID id,
            String channel,
            String collectionAccount,
            String externalReference,
            String accountReference,
            long amountMinor,
            long unallocatedMinor,
            Instant paidAt,
            String payerName,
            String payerPhone,
            String narrative,
            String status,
            long refundedMinor,
            java.time.LocalDate refundedOn,
            String refundReference,
            List<PaymentSuggestions.StoredSuggestion> suggestions) {

        PaymentSummary withSuggestions(List<PaymentSuggestions.StoredSuggestion> found) {
            return new PaymentSummary(
                    id,
                    channel,
                    collectionAccount,
                    externalReference,
                    accountReference,
                    amountMinor,
                    unallocatedMinor,
                    paidAt,
                    payerName,
                    payerPhone,
                    narrative,
                    status,
                    refundedMinor,
                    refundedOn,
                    refundReference,
                    found);
        }
    }

    /** @param waitingMinor the total not yet applied across the queue: the school's unapplied receipts */
    public record QueuePage(List<PaymentSummary> items, int page, int size, long total, long waitingMinor) {}

    /**
     * Who made a decision, by name: the name the audit log recorded for the same person, so the payment's page
     * and the audit log agree. For a query whose table alias {@code a} has school_id and decided_by.
     */
    private static final String DECIDED_BY_NAME = """
            (select e.actor_name from audit_event e
             where e.school_id = a.school_id and e.actor = a.decided_by
             order by e.occurred_at desc limit 1) as decided_by_name
            """;

    private static String name(String actor, String recorded) {
        return recorded != null ? recorded : AuditTrail.nameOf(actor);
    }

    /** @param decidedByName who decided, as the audit log names them: Peter Otieno, or Automatic matching */
    public record AllocationView(
            UUID id,
            UUID studentId,
            String admissionNumber,
            String fullName,
            long amountMinor,
            String method,
            Double confidence,
            String reason,
            String decidedBy,
            String decidedByName,
            Instant decidedAt,
            Instant reversedAt,
            String receiptNumber) {}

    public record DecisionView(
            String action, String reason, String decidedBy, String decidedByName, Instant decidedAt) {}

    /**
     * @param possibleDuplicateOf an earlier payment this one may repeat; null when there is none
     * @param payerIsGuardian whether the payer's number belongs to a guardian; null when no number came with it
     */
    public record PaymentDetail(
            PaymentSummary payment,
            List<AllocationView> allocations,
            List<DecisionView> decisions,
            DuplicateHint possibleDuplicateOf,
            Boolean payerIsGuardian) {}

    /** @param minutesEarlier how long before this payment the earlier one was made */
    public record DuplicateHint(UUID paymentId, String externalReference, Instant paidAt, int minutesEarlier) {}
}
