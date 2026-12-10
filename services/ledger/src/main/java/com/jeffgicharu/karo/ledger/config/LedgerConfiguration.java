package com.jeffgicharu.karo.ledger.config;

import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.messaging.DeadLetters;
import com.jeffgicharu.karo.messaging.MessagingProperties;
import com.jeffgicharu.karo.messaging.TopicDeclarations;
import java.time.Clock;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConfigurationPropertiesScan("com.jeffgicharu.karo.ledger")
class LedgerConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return new KaroClock(Clock.systemUTC());
    }

    /** The ledger publishes changes to students' accounts, so it declares their topic. */
    @Bean
    NewTopic studentAccountsTopic(MessagingProperties properties) {
        return new TopicDeclarations(properties).topic(Topics.STUDENT_ACCOUNTS);
    }

    /** The ledger consumes payments, so it owns the payments dead-letter topic. */
    @Bean
    NewTopic paymentsReceivedDeadLetterTopic(MessagingProperties properties) {
        return new TopicDeclarations(properties).topic(DeadLetters.topicFor(Topics.PAYMENTS_RECEIVED));
    }
}
