package com.jeffgicharu.karo.intake.config;

import com.jeffgicharu.karo.intake.adapter.in.mpesa.DarajaProperties;
import com.jeffgicharu.karo.intake.adapter.out.daraja.DarajaClient;
import com.jeffgicharu.karo.intake.adapter.out.daraja.DarajaRegistration;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class DarajaConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    DarajaClient darajaClient(DarajaProperties properties, Clock clock) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(5));
        requests.setReadTimeout(Duration.ofSeconds(20));
        return new DarajaClient(RestClient.builder().requestFactory(requests), properties, clock);
    }

    /** Named so it appears as the {@code daraja} component in intake's health. */
    @Bean(name = "darajaHealthIndicator")
    DarajaRegistration darajaRegistration(DarajaClient client, DarajaProperties properties) {
        return new DarajaRegistration(client, properties);
    }
}
