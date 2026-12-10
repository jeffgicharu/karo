package com.jeffgicharu.karo.messaging;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Remembers which events a consumer has applied, in the same transaction as the consumer's own changes.
 * A redelivered event is then recognised and skipped, which makes at-least-once delivery safe.
 *
 * <p>Requires a {@code processed_event} table in the service's schema; see the service migrations.
 */
public class ProcessedEvents {

    private final JdbcClient jdbc;

    public ProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims the event for this consumer. Must run inside the transaction that applies the event.
     *
     * @return {@code true} the first time, {@code false} if the consumer has already applied it
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean claim(String consumer, UUID eventId) {
        return jdbc.sql("""
                                insert into processed_event (consumer, event_id) values (:consumer, :eventId)
                                on conflict do nothing
                                """)
                        .param("consumer", consumer)
                        .param("eventId", eventId)
                        .update()
                == 1;
    }
}
