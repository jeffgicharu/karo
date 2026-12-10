package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.ledger.application.LedgerAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.AccountKind;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLedgerAccounts implements LedgerAccounts {

    private final JdbcClient jdbc;

    JdbcLedgerAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void openSchoolAccounts(UUID schoolId) {
        for (ChartOfAccounts account : ChartOfAccounts.values()) {
            insert(schoolId, account.code(), account.displayName(), account.kind(), null);
        }
    }

    @Override
    public UUID openStudentAccount(UUID schoolId, UUID studentId, String studentName) {
        return insert(
                schoolId,
                ChartOfAccounts.STUDENT_RECEIVABLES.code(),
                "Fees: " + studentName,
                AccountKind.ASSET,
                studentId);
    }

    @Override
    public UUID idOf(UUID schoolId, ChartOfAccounts account) {
        return jdbc.sql(
                        "select id from ledger_account where school_id = :schoolId and code = :code and student_id is null")
                .param("schoolId", schoolId)
                .param("code", account.code())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException(
                        "School " + schoolId + " has no " + account.displayName() + " account"));
    }

    @Override
    public long balanceOf(UUID schoolId, UUID ledgerAccountId) {
        return jdbc.sql("select balance_minor from ledger_account where id = :id and school_id = :schoolId")
                .param("id", ledgerAccountId)
                .param("schoolId", schoolId)
                .query(Long.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("No such account in this school"));
    }

    private UUID insert(UUID schoolId, String code, String name, AccountKind kind, UUID studentId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into ledger_account (id, school_id, code, name, kind, student_id)
                        values (:id, :schoolId, :code, :name, :kind, :studentId)
                        """)
                .param("id", id)
                .param("schoolId", schoolId)
                .param("code", code)
                .param("name", name)
                .param("kind", kind.name())
                .param("studentId", studentId)
                .update();
        return id;
    }
}
