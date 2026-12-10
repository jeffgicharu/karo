package com.jeffgicharu.karo.messaging;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Shows what is waiting in the dead-letter topics and sends it back for another try once the cause is
 * fixed. An actuator endpoint, so it is reachable only on the private network; see
 * docs/runbooks/dead-letters.md.
 *
 * <p>Replay reads a dead-letter topic with its own consumer group, from where the last replay stopped up to
 * the end at the moment of the call, and republishes each record to its original topic with the original
 * key, value and Karo headers. The consumers' de-duplication makes a record that already succeeded
 * harmless.
 */
@Endpoint(id = "deadletters")
public class DeadLetterReplay {

    static final String REPLAY_GROUP = "karo-dead-letter-replay";
    static final String REPLAYED_AT = "karo-replayed-at";

    private static final Logger log = LoggerFactory.getLogger(DeadLetterReplay.class);

    private final KafkaAdmin admin;
    private final KafkaTemplate<String, String> kafka;

    public DeadLetterReplay(KafkaAdmin admin, KafkaTemplate<String, String> kafka) {
        this.admin = admin;
        this.kafka = kafka;
    }

    /** Records waiting in each dead-letter topic: those the replay group has not yet sent back. */
    @ReadOperation
    public Map<String, Long> waiting() throws Exception {
        Map<String, Long> waiting = new LinkedHashMap<>();
        try (var consumer = consumer()) {
            for (String topic : deadLetterTopics()) {
                waiting.put(topic, backlog(consumer, partitions(consumer, topic)));
            }
        }
        return waiting;
    }

    /** Sends every waiting record in the dead-letter topic back to its original topic. */
    @WriteOperation
    public Map<String, Object> replay(@Selector String topic) {
        String original = DeadLetters.originalTopic(topic);
        int replayed = 0;
        try (var consumer = consumer()) {
            List<TopicPartition> partitions = partitions(consumer, topic);
            consumer.assign(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(Set.copyOf(partitions));
            for (TopicPartition partition : partitions) {
                OffsetAndMetadata start = committed.get(partition);
                consumer.seek(partition, start == null ? 0 : start.offset());
            }
            Map<TopicPartition, Long> position = new HashMap<>();
            while (!caughtUp(consumer, partitions, end)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
                    if (record.offset() >= end.get(new TopicPartition(record.topic(), record.partition()))) {
                        continue;
                    }
                    kafka.send(toOriginal(original, record)).get(10, TimeUnit.SECONDS);
                    position.put(new TopicPartition(record.topic(), record.partition()), record.offset() + 1);
                    replayed++;
                }
            }
            Map<TopicPartition, OffsetAndMetadata> commit = new HashMap<>();
            position.forEach((partition, offset) -> commit.put(partition, new OffsetAndMetadata(offset)));
            consumer.commitSync(commit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Replay interrupted after " + replayed + " records", e);
        } catch (Exception e) {
            throw new IllegalStateException("Replay stopped after " + replayed + " records: " + e.getMessage(), e);
        }
        log.info("Replayed {} records from {} to {}", replayed, topic, original);
        return Map.of("topic", topic, "replayedTo", original, "replayed", replayed);
    }

    private static ProducerRecord<String, String> toOriginal(String topic, ConsumerRecord<String, String> record) {
        var copy = new ProducerRecord<String, String>(topic, record.key(), record.value());
        for (Header header : record.headers()) {
            // Keep Karo's own headers; drop the failure details the dead-letter publisher added.
            if (header.key().startsWith("karo-")) {
                copy.headers().add(header);
            }
        }
        copy.headers().add(REPLAYED_AT, Instant.now().toString().getBytes(UTF_8));
        return copy;
    }

    private static boolean caughtUp(
            KafkaConsumer<String, String> consumer, List<TopicPartition> partitions, Map<TopicPartition, Long> end) {
        return partitions.stream().allMatch(p -> consumer.position(p) >= end.get(p));
    }

    private static long backlog(KafkaConsumer<String, String> consumer, List<TopicPartition> partitions) {
        Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
        Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(Set.copyOf(partitions));
        long waiting = 0;
        for (TopicPartition partition : partitions) {
            OffsetAndMetadata done = committed.get(partition);
            waiting += end.get(partition) - (done == null ? 0 : done.offset());
        }
        return waiting;
    }

    private static List<TopicPartition> partitions(KafkaConsumer<String, String> consumer, String topic) {
        List<TopicPartition> partitions = new ArrayList<>();
        for (PartitionInfo info : consumer.partitionsFor(topic, Duration.ofSeconds(5))) {
            partitions.add(new TopicPartition(topic, info.partition()));
        }
        return partitions;
    }

    private List<String> deadLetterTopics() throws Exception {
        try (AdminClient client = AdminClient.create(admin.getConfigurationProperties())) {
            return client.listTopics().names().get(5, TimeUnit.SECONDS).stream()
                    .filter(name -> name.endsWith(DeadLetters.SUFFIX))
                    .sorted()
                    .toList();
        }
    }

    private KafkaConsumer<String, String> consumer() {
        Map<String, Object> config = new HashMap<>(admin.getConfigurationProperties());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, REPLAY_GROUP);
        config.put(ConsumerConfig.CLIENT_ID_CONFIG, REPLAY_GROUP + "-" + UUID.randomUUID());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer());
    }
}
