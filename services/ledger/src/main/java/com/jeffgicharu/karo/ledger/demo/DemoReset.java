package com.jeffgicharu.karo.ledger.demo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes everything belonging to the demo school, so it can be seeded afresh. The journal's immutability
 * trigger allows this only for a school flagged as a demo, and only inside a transaction that sets
 * {@code karo.demo_reset}; see migration V3.
 */
@Component
class DemoReset {

    private static final Logger log = LoggerFactory.getLogger(DemoReset.class);

    /** Child tables first. Each statement is limited to the demo school's rows. */
    private static final List<String> DELETES = List.of(
            "delete from demo_history where school_id = :school",
            "delete from audit_event where school_id = :school",
            "delete from ai_call where school_id = :school",
            "delete from payment_suggestion where school_id = :school",
            "delete from payment_decision where school_id = :school",
            "delete from reminder_run where school_id = :school",
            "delete from payment_allocation where school_id = :school",
            "delete from invoice_line where invoice_id in (select id from invoice where school_id = :school)",
            "delete from invoice where school_id = :school",
            "delete from student_credit where school_id = :school",
            "delete from journal_line where entry_id in (select id from journal_entry where school_id = :school)",
            "delete from journal_entry where school_id = :school",
            "delete from payment where school_id = :school",
            "delete from ledger_account where school_id = :school",
            "delete from student_optional_item where student_id in (select id from student where school_id = :school)",
            "delete from student_guardian where student_id in (select id from student where school_id = :school)",
            "delete from guardian where school_id = :school",
            "delete from fee_structure_line where fee_structure_id in (select id from fee_structure where school_id = :school)",
            "delete from fee_structure where school_id = :school",
            "delete from fee_item where school_id = :school",
            "delete from student where school_id = :school",
            "delete from school_class where school_id = :school",
            "delete from academic_term where school_id = :school",
            "delete from collection_account where school_id = :school",
            "delete from document_sequence where school_id = :school",
            "delete from school where id = :school");

    private final JdbcClient jdbc;

    DemoReset(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Removes the school with this slug and all its data. Returns false if there was no such school. */
    @Transactional
    boolean reset(String slug) {
        Optional<UUID> school = jdbc.sql("select id from school where slug = :slug")
                .param("slug", slug)
                .query(UUID.class)
                .optional();
        if (school.isEmpty()) {
            return false;
        }
        jdbc.sql("update school set is_demo = true where id = :school")
                .param("school", school.get())
                .update();
        jdbc.sql("set local karo.demo_reset = 'on'").update();
        for (String delete : DELETES) {
            jdbc.sql(delete).param("school", school.get()).update();
        }
        log.info("Reset demo school {}", slug);
        return true;
    }
}
