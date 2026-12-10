package com.jeffgicharu.karo.messaging;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jeffgicharu.karo.events.EventHeaders;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Testcontainers
class OutboxIntegrationTest {

    static final String TOPIC = "test.events.v1";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka-native:4.4.0");

    @SpringBootApplication
    static class TestApplication {
        @Bean
        NewTopic testTopic(MessagingProperties properties) {
            return new TopicDeclarations(properties).topic(TOPIC);
        }
    }

    @Autowired
    Outbox outbox;

    @Autowired
    OutboxRelay relay;

    @Autowired
    ProcessedEvents processedEvents;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void emptyOutbox() {
        jdbc.sql("delete from outbox_event").update();
    }

    @Test
    void publishesCommittedEventsWithIdentityHeaders() {
        UUID eventId = transactions.execute(
                status -> outbox.append(TOPIC, "school-1", "SomethingHappened", 2, Map.of("amount", 1500)));

        assertThat(relay.relayBatch()).isEqualTo(1);
        assertThat(relay.relayBatch()).as("published rows are not sent again").isZero();

        ConsumerRecord<String, String> record = consume(eventId);
        assertThat(record.key()).isEqualTo("school-1");
        assertThat(record.value()).isEqualToIgnoringWhitespace("{\"amount\":1500}");
        assertThat(header(record, EventHeaders.EVENT_TYPE)).isEqualTo("SomethingHappened");
        assertThat(header(record, EventHeaders.EVENT_VERSION)).isEqualTo("2");

        InboundEvent inbound = InboundEvent.from(record);
        assertThat(inbound.id()).isEqualTo(eventId);
        assertThat(inbound.version()).isEqualTo(2);
    }

    @Test
    void dropsEventsWhenTheTransactionRollsBack() {
        transactions.executeWithoutResult(status -> {
            outbox.append(TOPIC, "school-1", "SomethingHappened", 1, Map.of());
            status.setRollbackOnly();
        });

        assertThat(relay.relayBatch()).isZero();
    }

    @Test
    void refusesToAppendOutsideATransaction() {
        assertThatThrownBy(() -> outbox.append(TOPIC, "k", "T", 1, Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void keepsPublishedEventsUntilTheRetentionWindowPasses() {
        transactions.execute(status -> outbox.append(TOPIC, "k", "T", 1, Map.of()));
        relay.relayBatch();

        assertThat(relay.purgePublished()).as("inside the retention window").isZero();

        jdbc.sql("update outbox_event set published_at = now() - interval '8 days'")
                .update();
        assertThat(relay.purgePublished()).isEqualTo(1);
    }

    @Test
    void claimsAnEventOncePerConsumer() {
        UUID eventId = UUID.randomUUID();

        assertThat(claim("ledger.payments", eventId)).isTrue();
        assertThat(claim("ledger.payments", eventId)).isFalse();
        assertThat(claim("notify.receipts", eventId))
                .as("another consumer handles the same event independently")
                .isTrue();
    }

    private boolean claim(String consumer, UUID eventId) {
        Boolean claimed = transactions.execute(status -> processedEvents.claim(consumer, eventId));
        return Boolean.TRUE.equals(claimed);
    }

    private static ConsumerRecord<String, String> consume(UUID eventId) {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (KafkaConsumer<String, String> consumer =
                new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(TOPIC));
            List<ConsumerRecord<String, String>> records = new ArrayList<>();
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (records.isEmpty() && System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (header(record, EventHeaders.EVENT_ID).equals(eventId.toString())) {
                        records.add(record);
                    }
                }
            }
            assertThat(records).hasSize(1);
            return records.getFirst();
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), UTF_8);
    }
}
