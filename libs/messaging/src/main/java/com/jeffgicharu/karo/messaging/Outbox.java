package com.jeffgicharu.karo.messaging;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records events to publish in the caller's database transaction. The relay sends them to Kafka after
 * the transaction commits, so an event exists if and only if the state change that caused it does.
 *
 * <p>Requires an {@code outbox_event} table in the service's schema; see the service migrations.
 */
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Adds an event to the outbox. Must run inside an existing transaction.
     *
     * @return the event's ID, which consumers use to de-duplicate
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(String topic, String partitionKey, String eventType, int eventVersion, Object payload) {
        UUID eventId = UUID.randomUUID();
        jdbc.sql("""
                        insert into outbox_event (id, topic, partition_key, event_type, event_version, payload, occurred_at)
                        values (:id, :topic, :key, :type, :version, cast(:payload as jsonb), :occurredAt)
                        """)
                .param("id", eventId)
                .param("topic", topic)
                .param("key", partitionKey)
                .param("type", eventType)
                .param("version", eventVersion)
                .param("payload", json.writeValueAsString(payload))
                .param("occurredAt", Timestamp.from(Instant.now()))
                .update();
        return eventId;
    }
}
