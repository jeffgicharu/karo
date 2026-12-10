package com.jeffgicharu.karo.ledger.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * How the ledger's REST API is described to the people who call it: through the gateway, signed in with a
 * session, which the gateway exchanges for a short-lived token before forwarding (ADR 14).
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    @Bean
    OpenAPI ledgerApi() {
        return new OpenAPI()
                .info(new Info().title("Karo ledger API").version("1").description("""
                                Students, fees, payments and the review queue of one school. Every request \
                                acts for the signed-in person and sees only their school; a parent sees only \
                                their own children. Amounts are whole cents of Kenyan shillings (KES 1 = 100). \
                                The dashboards read through GraphQL at /api/ledger/graphql; this API is for \
                                changes, files and integrations."""))
                .servers(List.of(new Server()
                        .url("https://karo.jeffgicharu.com/api/ledger")
                        .description("The live demo, through the gateway")))
                .components(new Components()
                        .addSecuritySchemes(
                                "session",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.COOKIE)
                                        .name("KARO_SESSION")
                                        .description("Set by signing in at /api/session/login or "
                                                + "/api/session/demo. Scripts cannot read it."))
                        .addSecuritySchemes(
                                "csrf",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.HEADER)
                                        .name("X-XSRF-TOKEN")
                                        .description("Required on every change: the value of the XSRF-TOKEN "
                                                + "cookie, which GET /api/session sets.")))
                .addSecurityItem(new SecurityRequirement().addList("session"));
    }
}
