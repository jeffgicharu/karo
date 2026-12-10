package com.jeffgicharu.karo.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.config.TopicBuilder;

/** Builds topic declarations with Karo's defaults. Topic auto-creation is off on the broker. */
public final class TopicDeclarations {

    private final MessagingProperties.Topics defaults;

    public TopicDeclarations(MessagingProperties properties) {
        this.defaults = properties.topics();
    }

    /** A topic and its dead-letter topic, with matching partition counts. */
    public NewTopic[] withDeadLetter(String topic) {
        return new NewTopic[] {topic(topic), topic(DeadLetters.topicFor(topic))};
    }

    public NewTopic topic(String name) {
        return TopicBuilder.name(name)
                .partitions(defaults.partitions())
                .replicas(defaults.replicationFactor())
                .build();
    }
}
