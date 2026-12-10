package com.jeffgicharu.karo.notify.messages;

import com.jeffgicharu.karo.notify.sms.SmsSender;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The table of messages to send and sent, with each one's state. */
@Repository
public class OutgoingMessages {

    private final JdbcClient jdbc;

    public OutgoingMessages(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Queues a message unless one with the same key already exists. Returns whether it was new. */
    public boolean enqueue(MessageComposer.Outgoing message, Instant notBefore) {
        return jdbc.sql("""
                        insert into sms_message (id, school_id, kind, dedupe_key, recipient_phone, recipient_name,
                                                 language, body, segments, status, next_attempt_at, expires_at)
                        values (:id, :school, :kind, :key, :phone, :name, :language, :body, :segments, 'PENDING',
                                :notBefore, :expiresAt)
                        on conflict (dedupe_key) do nothing
                        """)
                        .param("id", UUID.randomUUID())
                        .param("school", message.schoolId())
                        .param("kind", message.kind().name())
                        .param("key", message.dedupeKey())
                        .param("phone", message.recipient().phone())
                        .param("name", message.recipient().name())
                        .param("language", message.language())
                        .param("body", message.body())
                        .param("segments", SmsText.segments(message.body()))
                        .param("notBefore", Timestamp.from(notBefore))
                        .param("expiresAt", message.expiresAt() == null ? null : Timestamp.from(message.expiresAt()))
                        .update()
                == 1;
    }

    /**
     * Takes up to {@code limit} due messages for sending and leases them, so no other pass takes them too. A
     * lease that runs out (the service stopped mid-send) makes the message due again.
     */
    public List<Due> claimDue(Instant now, int limit, Duration lease) {
        return jdbc.sql("""
                        update sms_message set status = 'SENDING', attempts = attempts + 1, leased_until = :leaseEnd
                        where id in (
                            select id from sms_message
                            where next_attempt_at <= :now
                              and (status = 'PENDING' or (status = 'SENDING' and leased_until < :now))
                            order by next_attempt_at
                            limit :limit
                            for update skip locked)
                        returning id, kind, recipient_phone, body, attempts, expires_at
                        """)
                .param("now", Timestamp.from(now))
                .param("leaseEnd", Timestamp.from(now.plus(lease)))
                .param("limit", limit)
                .query((rs, n) -> new Due(
                        rs.getObject("id", UUID.class),
                        MessageKind.valueOf(rs.getString("kind")),
                        rs.getString("recipient_phone"),
                        rs.getString("body"),
                        rs.getInt("attempts"),
                        rs.getTimestamp("expires_at") == null
                                ? null
                                : rs.getTimestamp("expires_at").toInstant()))
                .list();
    }

    public void sent(UUID id, String provider, SmsSender.Sent receipt, Instant at) {
        jdbc.sql("""
                        update sms_message set status = 'SENT', sent_at = :at, provider = :provider,
                               provider_message_id = :messageId, provider_cost = :cost, leased_until = null,
                               last_error = null
                        where id = :id
                        """)
                .param("id", id)
                .param("at", Timestamp.from(at))
                .param("provider", provider)
                .param("messageId", receipt.messageId())
                .param("cost", receipt.cost())
                .update();
    }

    public void retryAt(UUID id, Instant next, String error) {
        jdbc.sql("""
                        update sms_message set status = 'PENDING', next_attempt_at = :next, leased_until = null,
                               last_error = :error
                        where id = :id
                        """)
                .param("id", id)
                .param("next", Timestamp.from(next))
                .param("error", error)
                .update();
    }

    public void finish(UUID id, String status, String error) {
        jdbc.sql("update sms_message set status = :status, leased_until = null, last_error = :error where id = :id")
                .param("id", id)
                .param("status", status)
                .param("error", error)
                .update();
    }

    /** How many messages are waiting, and how long the longest-waiting due one has waited. */
    public Backlog backlog(Instant now) {
        return jdbc.sql("""
                        select count(*) as waiting,
                               min(next_attempt_at) filter (where next_attempt_at <= :now) as oldest_due
                        from sms_message where status in ('PENDING', 'SENDING')
                        """)
                .param("now", Timestamp.from(now))
                .query((rs, n) -> new Backlog(
                        rs.getLong("waiting"),
                        rs.getTimestamp("oldest_due") == null
                                ? Duration.ZERO
                                : Duration.between(rs.getTimestamp("oldest_due").toInstant(), now)))
                .single();
    }

    public record Due(UUID id, MessageKind kind, String phone, String body, int attempts, Instant expiresAt) {}

    public record Backlog(long waiting, Duration oldestDueWait) {}
}
