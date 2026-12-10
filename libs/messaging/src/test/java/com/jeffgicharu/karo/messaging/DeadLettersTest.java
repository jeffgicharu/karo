package com.jeffgicharu.karo.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DeadLettersTest {

    @Test
    void namesDeadLetterTopicsAfterTheirSource() {
        assertThat(DeadLetters.topicFor("payments.received.v1")).isEqualTo("payments.received.v1.dlt");
        assertThat(DeadLetters.originalTopic("payments.received.v1.dlt")).isEqualTo("payments.received.v1");
    }

    @Test
    void rejectsTopicsThatAreNotDeadLetterTopics() {
        assertThatThrownBy(() -> DeadLetters.originalTopic("payments.received.v1"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
