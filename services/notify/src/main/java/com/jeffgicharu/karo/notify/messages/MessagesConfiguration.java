package com.jeffgicharu.karo.notify.messages;

import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.messaging.DeadLetters;
import com.jeffgicharu.karo.messaging.MessagingProperties;
import com.jeffgicharu.karo.messaging.TopicDeclarations;
import com.jeffgicharu.karo.notify.sms.SmsSender;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NotifyProperties.class)
class MessagesConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SmsTemplates smsTemplates() {
        return new SmsTemplates();
    }

    @Bean
    MessageComposer messageComposer(SmsTemplates templates) {
        return new MessageComposer(templates);
    }

    @Bean
    QuietHours quietHours(NotifyProperties properties) {
        return new QuietHours(properties.quietHours());
    }

    /** Named so it shows as the {@code smsDelivery} component in notify's health. */
    @Bean(name = "smsDeliveryHealthIndicator")
    SmsDispatcher smsDispatcher(
            OutgoingMessages messages,
            SmsSender sender,
            QuietHours quietHours,
            NotifyProperties properties,
            Clock clock,
            MeterRegistry meters) {
        return new SmsDispatcher(messages, sender, sender.provider(), quietHours, properties.dispatch(), clock, meters);
    }

    /** Notify consumes account events, so it owns their dead-letter topic. */
    @Bean
    NewTopic studentAccountsDeadLetterTopic(MessagingProperties properties) {
        return new TopicDeclarations(properties).topic(DeadLetters.topicFor(Topics.STUDENT_ACCOUNTS));
    }
}
