package com.jeffgicharu.karo.security;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How a service checks the tokens the gateway mints.
 *
 * @param issuer the expected {@code iss} claim
 * @param jwkSetUri where the gateway publishes its signing keys, on the internal network
 * @param audience the expected {@code aud} value
 * @param publicPaths request paths that need no token (Ant patterns), such as payment callbacks that carry
 *     their own secret
 */
@ConfigurationProperties("karo.security")
public record ServiceSecurityProperties(String issuer, URI jwkSetUri, String audience, List<String> publicPaths) {

    public static final String DEFAULT_AUDIENCE = "karo-services";

    public ServiceSecurityProperties {
        issuer = issuer != null ? issuer : "http://localhost:9100";
        jwkSetUri = jwkSetUri != null ? jwkSetUri : URI.create("http://localhost:9100/oauth2/jwks");
        audience = audience != null ? audience : DEFAULT_AUDIENCE;
        publicPaths = publicPaths != null ? List.copyOf(publicPaths) : List.of();
    }
}
