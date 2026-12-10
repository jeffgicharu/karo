package com.jeffgicharu.karo.testing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;

/** Redis, as in production. */
@TestConfiguration(proxyBeanMethods = false)
public class RedisContainer {

    public static final String IMAGE = "redis:8.8-alpine";

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>(IMAGE).withExposedPorts(6379);
    }
}
