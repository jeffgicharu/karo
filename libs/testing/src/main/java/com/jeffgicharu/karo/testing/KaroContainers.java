package com.jeffgicharu.karo.testing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * PostgreSQL and Kafka for integration tests, matching the versions used in production. Import single pieces
 * ({@link PostgresContainer}, {@link KafkaTestContainer}, {@link RedisContainer}) when a test needs fewer or
 * different ones. Spring caches the test context, so test classes with the same configuration share one set
 * of containers.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({PostgresContainer.class, KafkaTestContainer.class})
public class KaroContainers {}
