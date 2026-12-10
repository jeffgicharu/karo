package com.jeffgicharu.karo.messaging;

import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Dead-letter conventions. A record that keeps failing is retried with exponential backoff, then copied to
 * {@code <topic>.dlt} on the same partition with the failure recorded in its headers, and the consumer
 * moves on. Records that can never succeed skip the retries.
 */
public final class DeadLetters {

    public static final String SUFFIX = ".dlt";

    private DeadLetters() {}

    /** The dead-letter topic for a topic. */
    public static String topicFor(String topic) {
        return topic + SUFFIX;
    }

    /** The original topic for a dead-letter topic. */
    public static String originalTopic(String deadLetterTopic) {
        if (!deadLetterTopic.endsWith(SUFFIX)) {
            throw new IllegalArgumentException(deadLetterTopic + " is not a dead-letter topic");
        }
        return deadLetterTopic.substring(0, deadLetterTopic.length() - SUFFIX.length());
    }

    static DefaultErrorHandler errorHandler(KafkaOperations<String, String> kafka, MessagingProperties.Consumer retry) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafka, (record, failure) -> new TopicPartition(topicFor(record.topic()), record.partition()));
        ExponentialBackOff backOff =
                new ExponentialBackOff(retry.initialBackoff().toMillis(), 2.0);
        backOff.setMaxInterval(retry.maxBackoff().toMillis());
        backOff.setMaxAttempts(retry.maxAttempts() - 1);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(MalformedEventException.class, DeserializationException.class);
        return handler;
    }
}
