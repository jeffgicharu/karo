package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import jakarta.validation.constraints.Pattern;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Safaricom Daraja settings.
 *
 * @param callbackToken the secret path segment in the callback URLs registered with Safaricom. Daraja
 *     rejects URLs containing words such as "mpesa", "exe" or "sql", so the token is hex only.
 * @param baseUrl the Daraja environment; the sandbox unless explicitly changed
 * @param consumerKey the Daraja app's consumer key; blank disables calls to Daraja
 * @param consumerSecret the Daraja app's consumer secret
 * @param shortCode the paybill whose callbacks are registered
 * @param publicBaseUrl how Safaricom reaches intake from the internet, up to and including {@code /api/intake}
 * @param registerOnStartup whether to register the callback URLs when the service starts
 */
@Validated
@ConfigurationProperties("karo.daraja")
public record DarajaProperties(
        @Pattern(regexp = "[0-9a-f]{32,64}") String callbackToken,
        URI baseUrl,
        String consumerKey,
        String consumerSecret,
        String shortCode,
        URI publicBaseUrl,
        boolean registerOnStartup) {

    public DarajaProperties {
        baseUrl = baseUrl != null ? baseUrl : URI.create("https://sandbox.safaricom.co.ke");
    }

    public boolean credentialsConfigured() {
        return consumerKey != null && !consumerKey.isBlank() && consumerSecret != null && !consumerSecret.isBlank();
    }

    public URI confirmationUrl() {
        return URI.create(publicBaseUrl + "/c2b/" + callbackToken + "/confirm");
    }

    public URI validationUrl() {
        return URI.create(publicBaseUrl + "/c2b/" + callbackToken + "/validate");
    }
}
