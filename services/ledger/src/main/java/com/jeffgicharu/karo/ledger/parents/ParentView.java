package com.jeffgicharu.karo.ledger.parents;

import com.jeffgicharu.karo.ledger.billing.Statements;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a signed-in parent may see: the children for whom their verified phone number is a guardian, at any
 * school using Karo, with balances, statements and how to pay.
 */
@Service
public class ParentView {

    private final JdbcClient jdbc;
    private final Statements statements;
    private final Clock clock;

    public ParentView(JdbcClient jdbc, Statements statements, Clock clock) {
        this.clock = clock;
        this.jdbc = jdbc;
        this.statements = statements;
    }

    /** The guardian's name if this phone belongs to any guardian, for the gateway's sign-in check. */
    @Transactional(readOnly = true)
    public Optional<String> guardianName(String phone) {
        return jdbc.sql("select full_name from guardian where phone = :phone order by created_at limit 1")
                .param("phone", phone)
                .query(String.class)
                .optional();
    }

    @Transactional(readOnly = true)
    public List<Child> children(String phone) {
        return jdbc.sql("""
                        select distinct s.id, s.school_id, sc.name as school_name, s.admission_number, s.full_name,
                               coalesce(c.name || coalesce(' ' || c.stream, ''), '') as class_name,
                               a.balance_minor,
                               """ + com.jeffgicharu.karo.ledger.reports.Reports.OVERDUE + """
                               , (select min(i.due_on) from invoice i
                                  where i.student_id = s.id and i.due_on > :today) as next_due_on,
                               (select ca.account_number from collection_account ca
                                where ca.school_id = s.school_id and ca.channel = 'MPESA_PAYBILL'
                                order by ca.created_at limit 1) as paybill
                        from guardian g
                        join student_guardian sg on sg.guardian_id = g.id
                        join student s on s.id = sg.student_id and s.school_id = g.school_id
                        join school sc on sc.id = s.school_id
                        join ledger_account a on a.student_id = s.id
                        left join school_class c on c.id = s.class_id
                        where g.phone = :phone and s.status = 'ACTIVE'
                        order by sc.name, s.full_name
                        """)
                .param("phone", phone)
                .param("today", LocalDate.now(clock.withZone(com.jeffgicharu.karo.ledger.reports.Reports.NAIROBI)))
                .query((rs, n) -> new Child(
                        rs.getObject("id", UUID.class),
                        rs.getObject("school_id", UUID.class),
                        rs.getString("school_name"),
                        rs.getString("admission_number"),
                        rs.getString("full_name"),
                        rs.getString("class_name"),
                        rs.getLong("balance_minor"),
                        rs.getLong("overdue_minor"),
                        rs.getLong("balance_minor") > rs.getLong("overdue_minor")
                                ? rs.getObject("next_due_on", LocalDate.class)
                                : null,
                        rs.getString("paybill")))
                .list();
    }

    @Transactional(readOnly = true)
    public Statements.Statement statement(String phone, UUID studentId) {
        Child child = children(phone).stream()
                .filter(c -> c.studentId().equals(studentId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Student"));
        return statements.forStudent(child.schoolId(), studentId);
    }

    /**
     * @param balanceMinor positive when fees are owed, negative when paid ahead; includes fees not due yet
     * @param overdueMinor the part of the balance past its due date
     * @param nextDueOn when the part not yet due falls due; null if nothing is owed ahead
     * @param paybill the school's M-Pesa paybill; the account number to use is the admission number
     */
    public record Child(
            UUID studentId,
            UUID schoolId,
            String schoolName,
            String admissionNumber,
            String fullName,
            String className,
            long balanceMinor,
            long overdueMinor,
            LocalDate nextDueOn,
            String paybill) {}
}
