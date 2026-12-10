package com.jeffgicharu.karo.intake.adapter.in.bankfeed;

import com.jeffgicharu.karo.intake.application.PaymentIntake;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BankFeedProperties.class)
class BankFeedConfiguration {

    /** Named so it appears as the {@code bankFeed} component in intake's health. */
    @Bean(name = "bankFeedHealthIndicator")
    BankFeedPoller bankFeedPoller(
            BankFeedProperties properties, PaymentIntake intake, JdbcClient jdbc, JsonMapper json) {
        BankFeedClient client = properties.endpoint() == null ? null : new BankFeedClient(properties);
        return new BankFeedPoller(client, properties, intake, jdbc, json);
    }
}
