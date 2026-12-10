package com.jeffgicharu.karo.messaging;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.events.EventHeaders;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes committed outbox rows to Kafka, oldest first, and marks them published.
 *
 * <p>Delivery is at-least-once: if the process dies after Kafka acknowledges a batch but before the rows
 * are marked, the batch is sent again on restart. Consumers de-duplicate by event ID. Rows are locked
 * with {@code SKIP LOCKED}, so a second instance never sends the same row concurrently.
 */
public class OutboxRelay implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final KafkaTemplate<String, String> kafka;
    private final MessagingProperties.Outbox settings;
    private final Counter published;
    private final Counter failures;

    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    public OutboxRelay(
            JdbcClient jdbc,
            TransactionTemplate transactions,
            KafkaTemplate<String, String> kafka,
            MessagingProperties.Outbox settings,
            MeterRegistry meters) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.kafka = kafka;
        this.settings = settings;
        this.published = Counter.builder("karo.outbox.published")
                .description("Outbox events sent to Kafka")
                .register(meters);
        this.failures = Counter.builder("karo.outbox.failures")
                .description("Outbox batches that Kafka did not acknowledge")
                .register(meters);
        Gauge.builder("karo.outbox.pending", this, OutboxRelay::pendingCount)
                .description("Committed events not yet sent to Kafka")
                .register(meters);
    }

    /** Sends one batch. Returns how many events were published. */
    public int relayBatch() {
        Integer count = transactions.execute(status -> {
            List<PendingEvent> batch = jdbc.sql("""
                            select id, topic, partition_key, event_type, event_version, payload::text as payload, occurred_at
                            from outbox_event
                            where published_at is null
                            order by position
                            limit :limit
                            for update skip locked
                            """)
                    .param("limit", settings.batchSize())
                    .query((rs, n) -> new PendingEvent(
                            rs.getObject("id", UUID.class),
                            rs.getString("topic"),
                            rs.getString("partition_key"),
                            rs.getString("event_type"),
                            rs.getInt("event_version"),
                            rs.getString("payload"),
                            rs.getTimestamp("occurred_at").toInstant()))
                    .list();
            if (batch.isEmpty()) {
                return 0;
            }
            List<UUID> sent = send(batch);
            if (!sent.isEmpty()) {
                jdbc.sql("update outbox_event set published_at = now() where id in (:ids)")
                        .param("ids", sent)
                        .update();
            }
            return sent.size();
        });
        int sentCount = count == null ? 0 : count;
        published.increment(sentCount);
        return sentCount;
    }

    /** Deletes published events older than the retention window. Returns how many were removed. */
    public int purgePublished() {
        return jdbc.sql("delete from outbox_event where published_at < :cutoff")
                .param("cutoff", java.sql.Timestamp.from(Instant.now().minus(settings.retention())))
                .update();
    }

    private List<UUID> send(List<PendingEvent> batch) {
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(batch.size());
        for (PendingEvent event : batch) {
            futures.add(kafka.send(event.toRecord()));
        }
        List<UUID> sent = new ArrayList<>(batch.size());
        for (int i = 0; i < batch.size(); i++) {
            try {
                futures.get(i).get(settings.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                sent.add(batch.get(i).id());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                // Stop at the first failure so later events are not marked ahead of an earlier one.
                failures.increment();
                log.warn(
                        "Kafka did not acknowledge outbox event {}; it will be retried",
                        batch.get(i).id(),
                        e);
                break;
            }
        }
        return sent;
    }

    private void drain() {
        try {
            int sent;
            do {
                sent = relayBatch();
            } while (running && sent == settings.batchSize());
        } catch (RuntimeException e) {
            log.warn("Outbox relay pass failed; retrying after {}", settings.pollInterval(), e);
        }
    }

    private void purge() {
        try {
            int removed = purgePublished();
            if (removed > 0) {
                log.info("Removed {} published outbox events older than {}", removed, settings.retention());
            }
        } catch (RuntimeException e) {
            log.warn("Outbox purge failed", e);
        }
    }

    private double pendingCount() {
        if (!running) {
            return Double.NaN;
        }
        Long pending = jdbc.sql("select count(*) from outbox_event where published_at is null")
                .query(Long.class)
                .single();
        return pending == null ? 0 : pending;
    }

    @Override
    public void start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("outbox-relay").daemon().factory());
        running = true;
        long interval = settings.pollInterval().toMillis();
        scheduler.scheduleWithFixedDelay(this::drain, interval, interval, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::purge, 1, 60, TimeUnit.MINUTES);
    }

    @Override
    public void stop() {
        running = false;
        if (scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(settings.sendTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isAutoStartup() {
        return settings.relayEnabled();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Stop after the web server and listeners, so events written during shutdown still go out.
        return Integer.MAX_VALUE - 1024;
    }

    private record PendingEvent(
            UUID id, String topic, String key, String type, int version, String payload, Instant occurredAt) {

        ProducerRecord<String, String> toRecord() {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
            record.headers()
                    .add(EventHeaders.EVENT_ID, id.toString().getBytes(UTF_8))
                    .add(EventHeaders.EVENT_TYPE, type.getBytes(UTF_8))
                    .add(EventHeaders.EVENT_VERSION, Integer.toString(version).getBytes(UTF_8))
                    .add(EventHeaders.OCCURRED_AT, occurredAt.toString().getBytes(UTF_8));
            return record;
        }
    }
}
