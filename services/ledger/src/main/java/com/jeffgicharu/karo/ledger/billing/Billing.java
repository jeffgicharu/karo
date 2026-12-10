package com.jeffgicharu.karo.ledger.billing;

import com.jeffgicharu.karo.ledger.application.Journal;
import com.jeffgicharu.karo.ledger.application.LedgerAccounts;
import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.EntryType;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.student.Student;
import com.jeffgicharu.karo.ledger.setup.AcademicTerm;
import com.jeffgicharu.karo.ledger.setup.FeeItem;
import com.jeffgicharu.karo.ledger.setup.FeeStructure;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Charges students: term invoices in bulk, one-off charges, and credits such as bursaries. Each posts a
 * balanced journal entry against the student's account in the same transaction as the document itself.
 */
@Service
public class Billing {

    private static final Logger log = LoggerFactory.getLogger(Billing.class);

    /** How long a family has to pay a one-off charge, unless the bursar sets a date. */
    public static final int CHARGE_DAYS_TO_PAY = 14;

    private static final java.time.format.DateTimeFormatter DUE =
            java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK);

    private final SchoolSetup setup;
    private final Students students;
    private final LedgerAccounts accounts;
    private final Journal journal;
    private final DocumentNumbers numbers;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final AuditTrail audit;
    private final Clock clock;

    public Billing(
            SchoolSetup setup,
            Students students,
            LedgerAccounts accounts,
            Journal journal,
            DocumentNumbers numbers,
            JdbcClient jdbc,
            TransactionTemplate transactions,
            AuditTrail audit,
            Clock clock) {
        this.audit = audit;
        this.clock = clock;
        this.setup = setup;
        this.students = students;
        this.accounts = accounts;
        this.journal = journal;
        this.numbers = numbers;
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /**
     * Issues a term invoice to every active student in every class that has a fee structure for the term.
     * Students who already have one are skipped, so the run can safely be repeated, for example after new
     * students join. Each invoice commits on its own.
     */
    public InvoiceRun issueTermInvoices(UUID schoolId, UUID termId, String issuedBy) {
        return issueTermInvoices(schoolId, termId, null, issuedBy);
    }

    /**
     * As {@link #issueTermInvoices(UUID, UUID, String)}, due on the given day: by default the day the term
     * starts, or today if the term has already started.
     */
    public InvoiceRun issueTermInvoices(UUID schoolId, UUID termId, LocalDate dueOn, String issuedBy) {
        AcademicTerm term = setup.term(schoolId, termId);
        LocalDate today = today();
        LocalDate due = dueOn != null ? dueOn : term.startsOn().isAfter(today) ? term.startsOn() : today;
        Map<UUID, FeeItem> items =
                setup.feeItems(schoolId).stream().collect(Collectors.toMap(FeeItem::id, Function.identity()));
        int issued = 0;
        int skipped = 0;
        long totalMinor = 0;
        for (FeeStructure structure : setup.feeStructures(schoolId, termId)) {
            List<UUID> classStudents = jdbc.sql("""
                            select s.id from student s
                            where s.school_id = :schoolId and s.class_id = :classId and s.status = 'ACTIVE'
                              and not exists (select 1 from invoice i
                                              where i.student_id = s.id and i.term_id = :termId and i.kind = 'TERM')
                            order by s.admission_number
                            """)
                    .param("schoolId", schoolId)
                    .param("classId", structure.classId())
                    .param("termId", termId)
                    .query(UUID.class)
                    .list();
            for (UUID studentId : classStudents) {
                Long total = transactions.execute(
                        status -> issueTermInvoice(schoolId, term, structure, items, studentId, due, issuedBy));
                if (total == null || total == 0) {
                    skipped++;
                } else {
                    issued++;
                    totalMinor += total;
                }
            }
        }
        log.info("Issued {} term invoices for {} ({} skipped)", issued, term.name(), skipped);
        if (issued > 0) {
            String summary = issued + (issued == 1 ? " invoice" : " invoices") + " for " + term.name() + ", "
                    + AuditTrail.kes(totalMinor) + " in total, due " + DUE.format(due)
                    + (skipped > 0 ? " (" + skipped + " already invoiced)" : "");
            transactions.executeWithoutResult(status ->
                    audit.record(schoolId, AuditAction.INVOICES_ISSUED, "TERM", termId, summary, null, issuedBy));
        }
        return new InvoiceRun(issued, skipped, totalMinor);
    }

    private long issueTermInvoice(
            UUID schoolId,
            AcademicTerm term,
            FeeStructure structure,
            Map<UUID, FeeItem> items,
            UUID studentId,
            LocalDate dueOn,
            String issuedBy) {
        Set<UUID> optedIn = Set.copyOf(jdbc.sql("select fee_item_id from student_optional_item where student_id = :id")
                .param("id", studentId)
                .query(UUID.class)
                .list());
        List<InvoiceLine> lines = new ArrayList<>();
        structure.amounts().entrySet().stream()
                .map(e -> Map.entry(items.get(e.getKey()), e.getValue()))
                .filter(e -> e.getKey() != null
                        && (!e.getKey().optional()
                                || optedIn.contains(e.getKey().id())))
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(FeeItem::code)))
                .forEach(e ->
                        lines.add(new InvoiceLine(e.getKey().id(), e.getKey().name(), e.getValue())));
        if (lines.isEmpty()) {
            return 0;
        }
        Student student = students.findById(schoolId, studentId).orElseThrow(() -> new NotFoundException("Student"));
        return issue(schoolId, student, term.id(), "TERM", term.name() + " fees", lines, dueOn, issuedBy);
    }

    /** A one-off charge, such as a trip or a replaced textbook, due in {@value #CHARGE_DAYS_TO_PAY} days. */
    @Transactional
    public long charge(UUID schoolId, UUID studentId, String description, long amountMinor, String issuedBy) {
        return charge(schoolId, studentId, description, amountMinor, null, issuedBy);
    }

    /** A one-off charge due on the given day, or in {@value #CHARGE_DAYS_TO_PAY} days if none is given. */
    @Transactional
    public long charge(
            UUID schoolId, UUID studentId, String description, long amountMinor, LocalDate dueOn, String issuedBy) {
        if (amountMinor <= 0) {
            throw new SetupRuleException("A charge must be positive");
        }
        Student student = students.findById(schoolId, studentId).orElseThrow(() -> new NotFoundException("Student"));
        long charged = issue(
                schoolId,
                student,
                null,
                "CHARGE",
                description,
                List.of(new InvoiceLine(null, description, amountMinor)),
                dueOn != null ? dueOn : today().plusDays(CHARGE_DAYS_TO_PAY),
                issuedBy);
        audit.record(
                schoolId,
                AuditAction.CHARGE_ADDED,
                "STUDENT",
                studentId,
                AuditTrail.kes(amountMinor) + " charged to " + student.fullName() + " (" + student.admissionNumber()
                        + "): " + description,
                null,
                issuedBy);
        return charged;
    }

    /** A bursary, discount or waiver: reduces what the student owes. */
    @Transactional
    public UUID grantCredit(
            UUID schoolId,
            UUID studentId,
            UUID termId,
            CreditKind kind,
            String description,
            long amountMinor,
            String grantedBy) {
        if (amountMinor <= 0) {
            throw new SetupRuleException("A credit must be positive");
        }
        if (termId != null) {
            setup.term(schoolId, termId);
        }
        Student student = students.findById(schoolId, studentId).orElseThrow(() -> new NotFoundException("Student"));
        UUID creditId = UUID.randomUUID();
        UUID entryId = journal.post(new JournalEntryDraft(
                schoolId,
                EntryType.CREDIT,
                kind.label() + ": " + description,
                clock.instant(),
                grantedBy,
                "CREDIT",
                creditId,
                List.of(
                        PostingLine.debit(
                                accounts.idOf(schoolId, ChartOfAccounts.BURSARIES_AND_DISCOUNTS), amountMinor),
                        PostingLine.credit(student.receivableAccountId(), amountMinor))));
        jdbc.sql("""
                        insert into student_credit (id, school_id, student_id, term_id, kind, description, amount_minor,
                                                    granted_by, journal_entry_id, granted_at)
                        values (:id, :schoolId, :studentId, :termId, :kind, :description, :amount, :grantedBy, :entryId,
                                :at)
                        """)
                .param("id", creditId)
                .param("schoolId", schoolId)
                .param("studentId", studentId)
                .param("termId", termId)
                .param("kind", kind.name())
                .param("description", description)
                .param("amount", amountMinor)
                .param("grantedBy", grantedBy)
                .param("entryId", entryId)
                .param("at", java.sql.Timestamp.from(clock.instant()))
                .update();
        audit.record(
                schoolId,
                AuditAction.CREDIT_GRANTED,
                "STUDENT",
                studentId,
                kind.label() + " of " + AuditTrail.kes(amountMinor) + " for " + student.fullName() + " ("
                        + student.admissionNumber() + "): " + description,
                java.util.Map.of("creditId", creditId),
                grantedBy);
        return creditId;
    }

    private long issue(
            UUID schoolId,
            Student student,
            UUID termId,
            String kind,
            String description,
            List<InvoiceLine> lines,
            LocalDate dueOn,
            String issuedBy) {
        long total = lines.stream().mapToLong(InvoiceLine::amountMinor).sum();
        UUID invoiceId = UUID.randomUUID();
        String number = numbers.next(schoolId, "INV");
        UUID entryId = journal.post(new JournalEntryDraft(
                schoolId,
                EntryType.INVOICE,
                number + " " + description,
                clock.instant(),
                issuedBy,
                "INVOICE",
                invoiceId,
                List.of(
                        PostingLine.debit(student.receivableAccountId(), total),
                        PostingLine.credit(accounts.idOf(schoolId, ChartOfAccounts.FEE_INCOME), total))));
        jdbc.sql("""
                        insert into invoice (id, school_id, student_id, term_id, kind, number, total_minor, issued_by,
                                             journal_entry_id, issued_at, due_on)
                        values (:id, :schoolId, :studentId, :termId, :kind, :number, :total, :issuedBy, :entryId, :at,
                                :dueOn)
                        """)
                .param("id", invoiceId)
                .param("schoolId", schoolId)
                .param("studentId", student.id())
                .param("termId", termId)
                .param("kind", kind)
                .param("number", number)
                .param("total", total)
                .param("issuedBy", issuedBy)
                .param("entryId", entryId)
                .param("at", java.sql.Timestamp.from(clock.instant()))
                .param("dueOn", dueOn)
                .update();
        int lineNumber = 1;
        for (InvoiceLine line : lines) {
            jdbc.sql("""
                            insert into invoice_line (invoice_id, line_number, fee_item_id, description, amount_minor)
                            values (:invoiceId, :lineNumber, :feeItemId, :description, :amount)
                            """)
                    .param("invoiceId", invoiceId)
                    .param("lineNumber", lineNumber++)
                    .param("feeItemId", line.feeItemId())
                    .param("description", line.description())
                    .param("amount", line.amountMinor())
                    .update();
        }
        return total;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(java.time.ZoneId.of("Africa/Nairobi")));
    }

    private record InvoiceLine(UUID feeItemId, String description, long amountMinor) {}

    public record InvoiceRun(int issued, int skipped, long totalMinor) {}

    public enum CreditKind {
        BURSARY("Bursary"),
        DISCOUNT("Discount"),
        WAIVER("Waiver");

        private final String label;

        CreditKind(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }
}
