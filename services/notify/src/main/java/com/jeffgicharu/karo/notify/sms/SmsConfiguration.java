package com.jeffgicharu.karo.notify.sms;

import com.jeffgicharu.karo.notify.messages.NotifyProperties;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class SmsConfiguration {

    /** Africa's Talking when an API key is configured; otherwise messages are logged, never sent. */
    @Bean
    @ConditionalOnMissingBean
    SmsSender smsSender(NotifyProperties properties, RestClient.Builder builder) {
        if (properties.africasTalking().usable()) {
            return new AfricasTalkingSmsSender(builder, properties.africasTalking());
        }
        LoggerFactory.getLogger(SmsConfiguration.class)
                .info("No Africa's Talking API key configured: text messages will be logged, not sent");
        return new LoggingSmsSender();
    }
}
