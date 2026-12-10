package com.jeffgicharu.karo.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the transactional outbox and Kafka topics.
 *
 * @param outbox how the outbox relay polls and how long published events are kept
 * @param topics defaults for topics a service declares
 * @param consumer retry behaviour before a record is sent to its dead-letter topic
 */
@ConfigurationProperties("karo.messaging")
public record MessagingProperties(Outbox outbox, Topics topics, Consumer consumer) {

    public MessagingProperties {
        outbox = outbox != null ? outbox : new Outbox(null, null, null, null, null);
        topics = topics != null ? topics : new Topics(null, null);
        consumer = consumer != null ? consumer : new Consumer(null, null, null);
    }

    /**
     * @param relayEnabled whether this instance publishes outbox rows to Kafka
     * @param pollInterval pause between polls when the outbox is empty
     * @param batchSize rows published per transaction
     * @param sendTimeout how long to wait for the broker to acknowledge a batch
     * @param retention how long published rows are kept, so they can be re-sent after a broker loss
     */
    public record Outbox(
            Boolean relayEnabled, Duration pollInterval, Integer batchSize, Duration sendTimeout, Duration retention) {
        public Outbox {
            relayEnabled = relayEnabled != null ? relayEnabled : Boolean.TRUE;
            pollInterval = pollInterval != null ? pollInterval : Duration.ofMillis(250);
            batchSize = batchSize != null ? batchSize : 200;
            sendTimeout = sendTimeout != null ? sendTimeout : Duration.ofSeconds(10);
            retention = retention != null ? retention : Duration.ofDays(7);
        }
    }

    /**
     * @param partitions partitions for topics created by Karo
     * @param replicationFactor replicas per partition; 1 on a single broker
     */
    public record Topics(Integer partitions, Short replicationFactor) {
        public Topics {
            partitions = partitions != null ? partitions : 3;
            replicationFactor = replicationFactor != null ? replicationFactor : (short) 1;
        }
    }

    /**
     * @param maxAttempts delivery attempts, including the first, before a record goes to the dead-letter topic
     * @param initialBackoff wait before the first retry
     * @param maxBackoff upper bound for the exponential backoff between retries
     */
    public record Consumer(Integer maxAttempts, Duration initialBackoff, Duration maxBackoff) {
        public Consumer {
            maxAttempts = maxAttempts != null ? maxAttempts : 5;
            initialBackoff = initialBackoff != null ? initialBackoff : Duration.ofMillis(500);
            maxBackoff = maxBackoff != null ? maxBackoff : Duration.ofSeconds(10);
        }
    }
}
