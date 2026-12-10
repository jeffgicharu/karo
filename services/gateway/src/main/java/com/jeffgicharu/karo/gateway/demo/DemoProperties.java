package com.jeffgicharu.karo.gateway.demo;

import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param enabled whether the public demo's one-click sign-in is available
 * @param schoolId the demo school; the ledger creates it with the same ID
 */
@ConfigurationProperties("karo.demo")
public record DemoProperties(boolean enabled, UUID schoolId) {}
