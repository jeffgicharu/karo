package com.jeffgicharu.karo.gateway.identity;

import com.jeffgicharu.karo.security.Role;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Staff accounts in the gateway's own schema. */
@Repository
public class StaffUsers {

    private final JdbcClient jdbc;

    public StaffUsers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StaffAccount> findActiveByEmail(String email) {
        return jdbc.sql("""
                        select id, email, display_name, password_hash, role, school_id
                        from staff_user where lower(email) = lower(:email) and status = 'ACTIVE'
                        """)
                .param("email", email)
                .query((rs, n) -> new StaffAccount(
                        new KaroUser(
                                rs.getObject("id", UUID.class),
                                rs.getString("display_name"),
                                Role.valueOf(rs.getString("role")),
                                rs.getObject("school_id", UUID.class),
                                rs.getString("email"),
                                null),
                        rs.getString("password_hash")))
                .optional();
    }

    public void create(UUID id, String email, String displayName, String passwordHash, Role role, UUID schoolId) {
        jdbc.sql("""
                        insert into staff_user (id, email, display_name, password_hash, role, school_id)
                        values (:id, :email, :displayName, :passwordHash, :role, :schoolId)
                        on conflict (id) do nothing
                        """)
                .param("id", id)
                .param("email", email)
                .param("displayName", displayName)
                .param("passwordHash", passwordHash)
                .param("role", role.name())
                .param("schoolId", schoolId)
                .update();
    }

    public void recordSignIn(UUID id) {
        jdbc.sql("update staff_user set last_signed_in_at = now() where id = :id")
                .param("id", id)
                .update();
    }

    /** An account with its password hash, for checking a sign-in attempt. Never leaves this package's callers. */
    public record StaffAccount(KaroUser user, String passwordHash) {}
}
