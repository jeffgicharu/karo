package com.jeffgicharu.karo.gateway.routing;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.removeRequestHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.stripPrefix;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.POST;
import static org.springframework.web.servlet.function.RequestPredicates.path;

import com.jeffgicharu.karo.gateway.security.InternalTokens;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Which public paths reach which internal service. Only paths listed here are forwarded; internal
 * services' actuator endpoints are never reachable from outside.
 */
@Configuration(proxyBeanMethods = false)
class Routes {

    /** Safaricom's callbacks: no session, no forwarded identity; intake checks the secret in the path. */
    @Bean
    RouterFunction<ServerResponse> mpesaCallbacks(@Value("${karo.services.intake}") URI intake) {
        return route("mpesa-callbacks")
                .route(POST("/api/intake/c2b/**"), http())
                .before(uri(intake))
                .before(stripPrefix(2))
                .before(removeRequestHeader(HttpHeaders.COOKIE))
                .before(removeRequestHeader(HttpHeaders.AUTHORIZATION))
                .build();
    }

    @Bean
    RouterFunction<ServerResponse> ledger(@Value("${karo.services.ledger}") URI ledger, InternalTokens tokens) {
        return route("ledger")
                .route(path("/api/ledger/**"), http())
                .before(uri(ledger))
                .before(stripPrefix(2))
                .before(new ForwardIdentity(tokens))
                .build();
    }
}
