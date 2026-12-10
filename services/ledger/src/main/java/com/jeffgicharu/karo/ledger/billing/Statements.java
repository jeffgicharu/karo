package com.jeffgicharu.karo.ledger.billing;

import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.domain.student.Student;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A student's statement: every entry on their account in the order it was posted, with the balance after
 * each. A positive balance is owed; a negative one is credit carried forward.
 */
@Service
public class Statements {

    private final Students students;
    private final JdbcClient jdbc;

    public Statements(Students students, JdbcClient jdbc) {
        this.students = students;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Statement forStudent(UUID schoolId, UUID studentId) {
        Student student = students.findById(schoolId, studentId).orElseThrow(() -> new NotFoundException("Student"));
        List<Line> lines = jdbc.sql("""
                        select e.effective_at, e.recorded_at, e.entry_type, e.description,
                               l.side, l.amount_minor, l.balance_after_minor
                        from journal_line l
                        join journal_entry e on e.id = l.entry_id
                        where l.ledger_account_id = :account and e.school_id = :schoolId
                        order by l.id
                        """)
                .param("account", student.receivableAccountId())
                .param("schoolId", schoolId)
                .query((rs, n) -> {
                    boolean debit = "D".equals(rs.getString("side"));
                    long amount = rs.getLong("amount_minor");
                    return new Line(
                            rs.getTimestamp("effective_at").toInstant(),
                            rs.getTimestamp("recorded_at").toInstant(),
                            rs.getString("entry_type"),
                            rs.getString("description"),
                            debit ? amount : 0,
                            debit ? 0 : amount,
                            rs.getLong("balance_after_minor"));
                })
                .list();
        long balance = lines.isEmpty() ? 0 : lines.getLast().balanceAfterMinor();
        return new Statement(student.id(), student.admissionNumber(), student.fullName(), balance, lines);
    }

    /**
     * @param chargedMinor what this line added to the amount owed
     * @param paidMinor what this line took off it: payments, bursaries, discounts
     */
    public record Line(
            Instant effectiveAt,
            Instant recordedAt,
            String type,
            String description,
            long chargedMinor,
            long paidMinor,
            long balanceAfterMinor) {}

    public record Statement(
            UUID studentId, String admissionNumber, String fullName, long balanceMinor, List<Line> lines) {}
}
