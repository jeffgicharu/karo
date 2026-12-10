package com.jeffgicharu.karo.intake.config;

import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.messaging.MessagingProperties;
import com.jeffgicharu.karo.messaging.TopicDeclarations;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConfigurationPropertiesScan("com.jeffgicharu.karo.intake")
class IntakeConfiguration {

    /** Intake owns the payments topic. Consumers declare their own dead-letter topics. */
    @Bean
    NewTopic paymentsReceivedTopic(MessagingProperties properties) {
        return new TopicDeclarations(properties).topic(Topics.PAYMENTS_RECEIVED);
    }
}
