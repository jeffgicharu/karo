package com.jeffgicharu.karo.simulators.bank.traffic;

import com.jeffgicharu.karo.simulators.bank.TransactionStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** The demo's day of payments, switched on only where it is wanted: the public demo. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TrafficProperties.class)
@ConditionalOnBooleanProperty("harambee.traffic.enabled")
class TrafficConfiguration {

    /** One payment in thirty or so is from someone who is not a parent. */
    static final double STRANGERS = 0.03;

    @Bean
    Traffic traffic(
            TrafficProperties properties,
            RestClient.Builder http,
            TransactionStore bank,
            Clock clock,
            MeterRegistry meters) {
        var random = new SecureRandom();
        return new Traffic(
                properties,
                new IntakeCallbacks(http, properties),
                new LedgerBalances(http, properties, clock),
                bank,
                new PaymentMaker(random, clock, properties.zone(), properties.paybill(), STRANGERS),
                random,
                clock,
                meters);
    }
}
