package com.jeffgicharu.karo.gateway.routing;

import com.jeffgicharu.karo.gateway.identity.KaroUser;
import com.jeffgicharu.karo.gateway.security.InternalTokens;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * Replaces whatever credentials a forwarded request carried with a fresh token for the signed-in person.
 * The session cookie never leaves the gateway, and a caller cannot smuggle in a token of their own.
 */
final class ForwardIdentity implements Function<ServerRequest, ServerRequest> {

    private final InternalTokens tokens;

    ForwardIdentity(InternalTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    public ServerRequest apply(ServerRequest request) {
        ServerRequest.Builder forwarded = ServerRequest.from(request).headers(headers -> {
            headers.remove(HttpHeaders.AUTHORIZATION);
            headers.remove(HttpHeaders.COOKIE);
            headers.remove("X-XSRF-TOKEN");
        });
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof KaroUser user) {
            forwarded.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.mint(user));
        }
        return forwarded.build();
    }
}
