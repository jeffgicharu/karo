package com.jeffgicharu.karo.ledger.receipts;

import com.jeffgicharu.karo.ledger.parents.ParentView;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Receipts for money applied to a student, as PDF. Staff see any receipt in their school; a parent sees only
 * receipts for their own children.
 */
@Service
public class Receipts {

    private final JdbcClient jdbc;
    private final ParentView parents;
    private final ReceiptPdf pdf = new ReceiptPdf();
    private final StatementPdf statementPdf = new StatementPdf();
    private final com.jeffgicharu.karo.ledger.billing.Statements statements;
    private final java.time.Clock clock;

    public Receipts(
            JdbcClient jdbc,
            ParentView parents,
            com.jeffgicharu.karo.ledger.billing.Statements statements,
            java.time.Clock clock) {
        this.jdbc = jdbc;
        this.parents = parents;
        this.statements = statements;
        this.clock = clock;
    }

    /** A student's statement of account as PDF, for staff of their school. */
    @Transactional(readOnly = true)
    public Rendered statementForSchool(UUID schoolId, UUID studentId) {
        return statement(schoolId, studentId);
    }

    /** A child's statement as PDF, for a parent whose phone is on the child's record. */
    @Transactional(readOnly = true)
    public Rendered statementForParent(String phone, UUID studentId) {
        var child = parents.children(phone).stream()
                .filter(c -> c.studentId().equals(studentId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Student"));
        return statement(child.schoolId(), studentId);
    }

    private Rendered statement(UUID schoolId, UUID studentId) {
        var statement = statements.forStudent(schoolId, studentId);
        var header = jdbc.sql("""
                        select sc.name as school_name, s.full_name, s.admission_number,
                               c.name || coalesce(' ' || c.stream, '') as class_name,
                               (select ca.account_number from collection_account ca
                                where ca.school_id = sc.id and ca.channel = 'MPESA_PAYBILL'
                                order by ca.created_at limit 1) as paybill
                        from student s join school sc on sc.id = s.school_id
                        left join school_class c on c.id = s.class_id
                        where s.id = :student and s.school_id = :school
                        """)
                .param("student", studentId)
                .param("school", schoolId)
                .query((rs, n) -> new StatementPdf.Header(
                        rs.getString("school_name"),
                        rs.getString("full_name"),
                        rs.getString("admission_number"),
                        rs.getString("class_name"),
                        rs.getString("paybill")))
                .single();
        String file = "statement-" + header.admissionNumber().replaceAll("[^A-Za-z0-9-]", "") + ".pdf";
        return new Rendered(file, statementPdf.render(header, statement, clock.instant()));
    }

    @Transactional(readOnly = true)
    public Rendered forSchool(UUID schoolId, UUID allocationId) {
        Receipt receipt = load(allocationId)
                .filter(r -> r.schoolId().equals(schoolId))
                .orElseThrow(() -> new NotFoundException("Receipt"));
        return new Rendered(receipt.fileName(), pdf.render(receipt));
    }

    @Transactional(readOnly = true)
    public Rendered forParent(String phone, UUID allocationId) {
        Receipt receipt = load(allocationId)
                .filter(r -> parents.children(phone).stream()
                        .anyMatch(c -> c.studentId().equals(r.studentId())))
                .orElseThrow(() -> new NotFoundException("Receipt"));
        return new Rendered(receipt.fileName(), pdf.render(receipt));
    }

    private java.util.Optional<Receipt> load(UUID allocationId) {
        return jdbc.sql("""
                        select pa.school_id, pa.student_id, pa.receipt_number, pa.amount_minor, pa.decided_at,
                               pa.reversed_at, sc.name as school_name, s.admission_number, s.full_name,
                               c.name || coalesce(' ' || c.stream, '') as class_name,
                               p.channel, p.external_reference, p.paid_at, p.payer_name, p.currency,
                               (select jl.balance_after_minor from journal_line jl
                                join ledger_account a on a.id = jl.ledger_account_id
                                where jl.entry_id = pa.journal_entry_id and a.student_id = pa.student_id) as balance_after
                        from payment_allocation pa
                        join school sc on sc.id = pa.school_id
                        join student s on s.id = pa.student_id
                        left join school_class c on c.id = s.class_id
                        join payment p on p.id = pa.payment_id
                        where pa.id = :id
                        """)
                .param("id", allocationId)
                .query((rs, n) -> new Receipt(
                        allocationId,
                        rs.getObject("school_id", UUID.class),
                        rs.getObject("student_id", UUID.class),
                        rs.getString("receipt_number"),
                        rs.getString("school_name"),
                        rs.getString("full_name"),
                        rs.getString("admission_number"),
                        rs.getString("class_name"),
                        rs.getLong("amount_minor"),
                        rs.getString("currency"),
                        rs.getString("channel"),
                        rs.getString("external_reference"),
                        rs.getTimestamp("paid_at").toInstant(),
                        rs.getString("payer_name"),
                        rs.getLong("balance_after"),
                        rs.getTimestamp("decided_at").toInstant(),
                        rs.getTimestamp("reversed_at") == null
                                ? null
                                : rs.getTimestamp("reversed_at").toInstant()))
                .optional();
    }

    /**
     * @param receiptNumber null for money applied before receipts were numbered
     * @param balanceAfterMinor what the student owed straight after this payment; negative when in credit
     * @param reversedAt when the application was undone; null if it stands
     */
    record Receipt(
            UUID allocationId,
            UUID schoolId,
            UUID studentId,
            String receiptNumber,
            String schoolName,
            String studentName,
            String admissionNumber,
            String className,
            long amountMinor,
            String currency,
            String channel,
            String externalReference,
            Instant paidAt,
            String payerName,
            long balanceAfterMinor,
            Instant issuedAt,
            Instant reversedAt) {

        String fileName() {
            return (receiptNumber != null ? receiptNumber : "receipt-" + allocationId) + ".pdf";
        }
    }

    public record Rendered(String fileName, byte[] pdf) {}
}
