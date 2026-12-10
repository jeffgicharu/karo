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

    public Receipts(JdbcClient jdbc, ParentView parents) {
        this.jdbc = jdbc;
        this.parents = parents;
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
