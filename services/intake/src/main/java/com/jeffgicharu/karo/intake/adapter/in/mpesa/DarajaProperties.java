package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param callbackToken the secret path segment in the callback URLs registered with Safaricom. Daraja
 *     rejects URLs containing words such as "mpesa", "exe" or "sql", so the token is hex only.
 */
@Validated
@ConfigurationProperties("karo.daraja")
record DarajaProperties(@Pattern(regexp = "[0-9a-f]{32,64}") String callbackToken) {}
