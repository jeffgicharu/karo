package com.jeffgicharu.karo.testing;

import com.jeffgicharu.karo.security.KaroJwtConverter;
import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.security.ServiceSecurityAutoConfiguration;
import com.jeffgicharu.karo.security.ServiceSecurityProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Signs tokens the way the gateway does, with a throwaway key, and makes the service under test trust
 * that key. Import with {@code @Import(TestTokens.Trust.class)} and use the static methods to build
 * {@code Authorization} headers.
 */
public final class TestTokens {

    public static final String ISSUER = "http://localhost:9100";

    private static final RSAKey KEY = generate();
    private static final NimbusJwtEncoder ENCODER = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(KEY)));

    private TestTokens() {}

    public static String bursar(UUID schoolId) {
        return bearer(
                UUID.randomUUID().toString(),
                Role.BURSAR,
                schoolId,
                null,
                ISSUER,
                ServiceSecurityProperties.DEFAULT_AUDIENCE);
    }

    public static String schoolAdmin(UUID schoolId) {
        return bearer(
                UUID.randomUUID().toString(),
                Role.SCHOOL_ADMIN,
                schoolId,
                null,
                ISSUER,
                ServiceSecurityProperties.DEFAULT_AUDIENCE);
    }

    public static String parent(String phone) {
        return bearer(
                UUID.randomUUID().toString(),
                Role.PARENT,
                null,
                phone,
                ISSUER,
                ServiceSecurityProperties.DEFAULT_AUDIENCE);
    }

    public static String platformAdmin() {
        return bearer(
                UUID.randomUUID().toString(),
                Role.PLATFORM_ADMIN,
                null,
                null,
                ISSUER,
                ServiceSecurityProperties.DEFAULT_AUDIENCE);
    }

    /** A fully specified token, for testing what the services refuse. */
    public static String bearer(
            String subject, Role role, UUID schoolId, String phone, String issuer, String audience) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(5)))
                .claim(KaroJwtConverter.ROLE, role.name())
                .claim(KaroJwtConverter.NAME, "Test " + role.name().toLowerCase());
        if (schoolId != null) {
            claims.claim(KaroJwtConverter.SCHOOL_ID, schoolId.toString());
        }
        if (phone != null) {
            claims.claim(KaroJwtConverter.PHONE, phone);
        }
        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.RS256).keyId(KEY.getKeyID()).build();
        String token = ENCODER.encode(JwtEncoderParameters.from(header, claims.build()))
                .getTokenValue();
        return "Bearer " + token;
    }

    private static RSAKey generate() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-" + UUID.randomUUID()).generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Replaces the service's key lookup with the test key, keeping the production validation rules. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Trust {

        @Bean
        @Primary
        JwtDecoder testJwtDecoder() throws Exception {
            NimbusJwtDecoder decoder =
                    NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(ServiceSecurityAutoConfiguration.validator(
                    new ServiceSecurityProperties(ISSUER, null, null, null)));
            return decoder;
        }
    }
}
