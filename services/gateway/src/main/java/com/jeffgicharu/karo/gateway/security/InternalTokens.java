package com.jeffgicharu.karo.gateway.security;

import com.jeffgicharu.karo.gateway.identity.KaroUser;
import com.jeffgicharu.karo.security.KaroJwtConverter;
import com.jeffgicharu.karo.security.ServiceSecurityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Mints the short-lived token the gateway attaches to every request it forwards for a signed-in person.
 * Services trust nothing else about the caller.
 */
public class InternalTokens {

    static final Duration LIFETIME = Duration.ofMinutes(5);

    private final JwtEncoder encoder;
    private final String issuer;
    private final Clock clock;

    public InternalTokens(JwtEncoder encoder, String issuer, Clock clock) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.clock = clock;
    }

    /** A token for the gateway itself, for its own calls to other services. */
    public String mintForService() {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject("gateway")
                .audience(List.of(ServiceSecurityProperties.DEFAULT_AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .claim(KaroJwtConverter.ROLE, com.jeffgicharu.karo.security.Role.SERVICE.name())
                .claim(KaroJwtConverter.NAME, "Karo gateway")
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                        JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
                .getTokenValue();
    }

    public String mint(KaroUser user) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject(user.id().toString())
                .audience(List.of(ServiceSecurityProperties.DEFAULT_AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .claim(KaroJwtConverter.ROLE, user.role().name())
                .claim(KaroJwtConverter.NAME, user.displayName());
        if (user.schoolId() != null) {
            claims.claim(KaroJwtConverter.SCHOOL_ID, user.schoolId().toString());
        }
        if (user.phone() != null) {
            claims.claim(KaroJwtConverter.PHONE, user.phone());
        }
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
