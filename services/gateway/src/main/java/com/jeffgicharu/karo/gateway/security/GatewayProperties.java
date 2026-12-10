package com.jeffgicharu.karo.gateway.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param issuer the public base URL that appears as {@code iss} in every token
 * @param signingKey Base64 PKCS#8 RSA private key; blank generates a temporary key
 * @param clients machine clients allowed to use the client-credentials grant
 */
@ConfigurationProperties("karo.gateway")
public record GatewayProperties(String issuer, String signingKey, List<Client> clients) {

    public GatewayProperties {
        issuer = issuer != null ? issuer : "http://localhost:9100";
        clients = clients != null ? List.copyOf(clients) : List.of();
    }

    /**
     * @param secretHash the client secret, hashed with a Spring Security encoder prefix, for example
     *     {@code {bcrypt}...}
     */
    public record Client(String id, String secretHash, List<String> scopes) {}
}
