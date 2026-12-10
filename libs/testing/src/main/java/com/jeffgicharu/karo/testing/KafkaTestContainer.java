package com.jeffgicharu.karo.testing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;

/** Kafka in KRaft mode: the native build of the production broker version, which starts in about a second. */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestContainer {

    public static final String IMAGE = "apache/kafka-native:4.4.0";

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer(IMAGE);
    }
}
