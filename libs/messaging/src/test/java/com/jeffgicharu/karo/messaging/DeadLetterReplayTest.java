package com.jeffgicharu.karo.messaging;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.events.EventHeaders;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Testcontainers
class DeadLetterReplayTest {

    static final String TOPIC = "replay.test.v1";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka-native:4.4.0");

    @SpringBootApplication
    static class TestApplication {
        @Bean
        NewTopic[] topics(MessagingProperties properties) {
            return new TopicDeclarations(properties).withDeadLetter(TOPIC);
        }
    }

    @Autowired
    DeadLetterReplay replay;

    @Autowired
    KafkaTemplate<String, String> template;

    @Test
    void sendsDeadLettersBackToTheirTopicOnceAndOnlyOnce() throws Exception {
        String eventId = UUID.randomUUID().toString();
        var dead = new ProducerRecord<>(DeadLetters.topicFor(TOPIC), "key-1", "{\"amount\":1}");
        dead.headers()
                .add(EventHeaders.EVENT_ID, eventId.getBytes(UTF_8))
                .add("kafka_dlt-exception-message", "ledger was down".getBytes(UTF_8));
        template.send(dead).get();

        assertThat(replay.waiting()).containsEntry(DeadLetters.topicFor(TOPIC), 1L);

        assertThat(replay.replay(DeadLetters.topicFor(TOPIC))).containsEntry("replayed", 1);
        assertThat(replay.waiting()).containsEntry(DeadLetters.topicFor(TOPIC), 0L);
        assertThat(replay.replay(DeadLetters.topicFor(TOPIC)))
                .as("nothing is sent twice")
                .containsEntry("replayed", 0);

        ConsumerRecord<String, String> back = readOne();
        assertThat(back.key()).isEqualTo("key-1");
        assertThat(back.value()).isEqualTo("{\"amount\":1}");
        assertThat(new String(back.headers().lastHeader(EventHeaders.EVENT_ID).value(), UTF_8))
                .isEqualTo(eventId);
        assertThat(back.headers().lastHeader("kafka_dlt-exception-message")).isNull();
        assertThat(back.headers().lastHeader(DeadLetterReplay.REPLAYED_AT)).isNotNull();
    }

    private static ConsumerRecord<String, String> readOne() {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG,
                "reader-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(TOPIC));
            List<ConsumerRecord<String, String>> records = new ArrayList<>();
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (records.isEmpty() && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(250)).forEach(records::add);
            }
            assertThat(records).hasSize(1);
            return records.getFirst();
        }
    }
}
