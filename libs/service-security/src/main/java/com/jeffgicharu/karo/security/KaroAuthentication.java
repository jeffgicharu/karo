package com.jeffgicharu.karo.security;

import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** An authenticated request whose principal is a {@link KaroPrincipal}. */
public final class KaroAuthentication extends AbstractAuthenticationToken {

    private final KaroPrincipal principal;
    private final transient Jwt token;

    KaroAuthentication(KaroPrincipal principal, Jwt token) {
        super(List.of(new SimpleGrantedAuthority(principal.role().authority())));
        this.principal = principal;
        this.token = token;
        setAuthenticated(true);
    }

    @Override
    public KaroPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public Jwt getCredentials() {
        return token;
    }

    @Override
    public String getName() {
        return principal.subject();
    }
}
