package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.ledger.application.Journal;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.accounting.Side;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class JdbcJournal implements Journal {

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcJournal(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID post(JournalEntryDraft entry) {
        UUID entryId = UUID.randomUUID();
        jdbc.sql("""
                        insert into journal_entry (id, school_id, entry_type, description, effective_at, recorded_at,
                                                   recorded_by, source_type, source_id)
                        values (:id, :schoolId, :type, :description, :effectiveAt, :recordedAt, :recordedBy,
                                :sourceType, :sourceId)
                        """)
                .param("id", entryId)
                .param("schoolId", entry.schoolId())
                .param("type", entry.type().name())
                .param("description", entry.description())
                .param("effectiveAt", Timestamp.from(entry.effectiveAt()))
                .param("recordedAt", Timestamp.from(clock.instant()))
                .param("recordedBy", entry.recordedBy())
                .param("sourceType", entry.sourceType())
                .param("sourceId", entry.sourceId())
                .update();
        // Lines arrive sorted by account, so balance rows are always locked in the same order.
        for (PostingLine line : entry.lines()) {
            long balanceAfter = jdbc.sql("""
                            update ledger_account set balance_minor = balance_minor + :delta
                            where id = :accountId and school_id = :schoolId
                            returning balance_minor
                            """)
                    .param("delta", line.side().signed(line.amountMinor()))
                    .param("accountId", line.ledgerAccountId())
                    .param("schoolId", entry.schoolId())
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() -> new IllegalArgumentException("Ledger account " + line.ledgerAccountId()
                            + " does not belong to school " + entry.schoolId()));
            jdbc.sql("""
                            insert into journal_line (entry_id, ledger_account_id, side, amount_minor, balance_after_minor)
                            values (:entryId, :accountId, :side, :amount, :balanceAfter)
                            """)
                    .param("entryId", entryId)
                    .param("accountId", line.ledgerAccountId())
                    .param("side", line.side() == Side.DEBIT ? "D" : "C")
                    .param("amount", line.amountMinor())
                    .param("balanceAfter", balanceAfter)
                    .update();
        }
        return entryId;
    }
}
