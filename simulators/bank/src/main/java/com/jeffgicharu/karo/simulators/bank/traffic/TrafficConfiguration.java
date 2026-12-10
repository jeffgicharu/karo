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

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TrafficProperties.class)
class TrafficConfiguration {

    @Bean
    PaymentMaker paymentMaker(TrafficProperties properties, Clock clock) {
        return new PaymentMaker(new SecureRandom(), clock, properties.zone(), properties.paybill());
    }

    @Bean
    IntakeCallbacks intakeCallbacks(RestClient.Builder builder, TrafficProperties properties) {
        return new IntakeCallbacks(builder, properties);
    }

    /** The background day of payments runs only where it is switched on: the public demo. */
    @Bean
    @ConditionalOnBooleanProperty("harambee.traffic.enabled")
    Traffic traffic(
            TrafficProperties properties,
            IntakeCallbacks intake,
            TransactionStore bank,
            PaymentMaker payments,
            Clock clock,
            MeterRegistry meters) {
        return new Traffic(properties, intake, bank, payments, new SecureRandom(), clock, meters);
    }
}
