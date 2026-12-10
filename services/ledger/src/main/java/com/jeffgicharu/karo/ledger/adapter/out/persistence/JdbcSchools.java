package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.domain.school.CollectionAccount;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSchools implements Schools {

    private final JdbcClient jdbc;

    JdbcSchools(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void create(UUID id, String name, String slug) {
        jdbc.sql("insert into school (id, name, slug) values (:id, :name, :slug)")
                .param("id", id)
                .param("name", name)
                .param("slug", slug)
                .update();
    }

    @Override
    public Optional<UUID> findIdBySlug(String slug) {
        return jdbc.sql("select id from school where slug = :slug")
                .param("slug", slug)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void markDemo(UUID schoolId) {
        jdbc.sql("update school set is_demo = true where id = :id")
                .param("id", schoolId)
                .update();
    }

    @Override
    public UUID addCollectionAccount(UUID schoolId, CollectionChannel channel, String accountNumber, String label) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into collection_account (id, school_id, channel, account_number, label)
                        values (:id, :schoolId, :channel, :accountNumber, :label)
                        """)
                .param("id", id)
                .param("schoolId", schoolId)
                .param("channel", channel.name())
                .param("accountNumber", accountNumber)
                .param("label", label)
                .update();
        return id;
    }

    @Override
    public java.util.List<AccountView> collectionAccounts(UUID schoolId) {
        return jdbc.sql("""
                        select id, channel, account_number, label from collection_account
                        where school_id = :school order by created_at
                        """)
                .param("school", schoolId)
                .query((rs, n) -> new AccountView(
                        rs.getObject("id", UUID.class),
                        CollectionChannel.valueOf(rs.getString("channel")),
                        rs.getString("account_number"),
                        rs.getString("label")))
                .list();
    }

    @Override
    public Optional<CollectionAccount> findCollectionAccount(CollectionChannel channel, String accountNumber) {
        return jdbc.sql("""
                        select id, school_id, channel, account_number from collection_account
                        where channel = :channel and account_number = :accountNumber
                        """)
                .param("channel", channel.name())
                .param("accountNumber", accountNumber)
                .query((rs, n) -> new CollectionAccount(
                        rs.getObject("id", UUID.class),
                        rs.getObject("school_id", UUID.class),
                        CollectionChannel.valueOf(rs.getString("channel")),
                        rs.getString("account_number")))
                .optional();
    }
}
