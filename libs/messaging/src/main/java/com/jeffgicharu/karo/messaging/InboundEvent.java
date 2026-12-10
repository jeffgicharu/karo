package com.jeffgicharu.karo.messaging;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.events.EventHeaders;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

/**
 * A Karo event as received from Kafka: identity and type from the headers, payload as raw JSON.
 *
 * @param id unique event ID, the de-duplication key
 * @param type event type name, for example {@code PaymentReceived}
 * @param version payload schema version
 * @param occurredAt when the producing service recorded the event
 * @param payload the JSON payload
 */
public record InboundEvent(UUID id, String type, int version, Instant occurredAt, String payload) {

    /**
     * Reads a record published by {@link OutboxRelay}.
     *
     * @throws MalformedEventException if a required header is missing or invalid; such a record can never
     *     succeed, so it goes straight to the dead-letter topic
     */
    public static InboundEvent from(ConsumerRecord<String, String> record) {
        try {
            return new InboundEvent(
                    UUID.fromString(header(record, EventHeaders.EVENT_ID)),
                    header(record, EventHeaders.EVENT_TYPE),
                    Integer.parseInt(header(record, EventHeaders.EVENT_VERSION)),
                    Instant.parse(header(record, EventHeaders.OCCURRED_AT)),
                    record.value());
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) {
            throw new MalformedEventException("Invalid event headers on " + coordinates(record), e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null) {
            throw new MalformedEventException("Missing header " + name + " on " + coordinates(record), null);
        }
        return new String(header.value(), UTF_8);
    }

    private static String coordinates(ConsumerRecord<?, ?> record) {
        return record.topic() + "-" + record.partition() + "@" + record.offset();
    }
}
