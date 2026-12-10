package com.jeffgicharu.karo.ledger.billing;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gap-free document numbers per school. The counter row is locked until the transaction that took a number
 * commits; if that transaction rolls back, so does the counter, so no number is skipped.
 */
@Component
public class DocumentNumbers {

    private final JdbcClient jdbc;

    public DocumentNumbers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(UUID schoolId, String prefix) {
        long value = jdbc.sql("""
                        insert into document_sequence (school_id, kind, next_value) values (:schoolId, :kind, 2)
                        on conflict (school_id, kind) do update set next_value = document_sequence.next_value + 1
                        returning next_value - 1
                        """)
                .param("schoolId", schoolId)
                .param("kind", prefix)
                .query(Long.class)
                .single();
        return "%s-%06d".formatted(prefix, value);
    }
}
