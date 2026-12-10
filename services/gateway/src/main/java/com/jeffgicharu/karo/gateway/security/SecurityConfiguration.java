package com.jeffgicharu.karo.gateway.security;

import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.security.ServiceSecurityProperties;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Two filter chains. The first serves the OAuth2 endpoints (keys, tokens for machine clients, discovery).
 * The second protects everything else with the browser session (ADR 14).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayProperties.class)
class SecurityConfiguration {

    /** Paths that need no session. Payment callbacks carry their own secret, checked by intake. */
    private static final String[] PUBLIC_API = {
        "/api/status",
        "/api/session",
        "/api/session/login",
        "/api/session/demo",
        "/api/session/otp",
        "/api/session/otp/verify",
        "/api/intake/c2b/**"
    };

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerChain(HttpSecurity http) throws Exception {
        var authorizationServer = new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(authorizationServer.getEndpointsMatcher())
                .with(authorizationServer, server -> server.oidc(oidc -> {}))
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers(authorizationServer.getEndpointsMatcher()));
        return http.build();
    }

    /** Service-to-service paths: never routed from outside. */
    static final RequestMatcher INTERNAL =
            PathPatternRequestMatcher.withDefaults().matcher("/api/*/internal/**");

    @Bean
    @Order(2)
    SecurityFilterChain applicationChain(HttpSecurity http, SecurityContextRepository contexts) throws Exception {
        http.authorizeHttpRequests(requests -> requests.requestMatchers("/actuator/**")
                        .permitAll()
                        // Service-to-service paths are never reachable from outside, signed in or not.
                        .requestMatchers("/api/*/internal/**")
                        .denyAll()
                        .requestMatchers(PUBLIC_API)
                        .permitAll()
                        .requestMatchers("/api/**")
                        .authenticated()
                        .anyRequest()
                        .denyAll())
                .securityContext(context -> context.securityContextRepository(contexts))
                // Internal paths answer 404, signed in or not, as if they did not exist. Both entry points are
                // defaults: setting a main one would switch the per-path defaults off.
                .exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.NOT_FOUND), INTERNAL)
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), AnyRequestMatcher.INSTANCE)
                        .defaultAccessDeniedHandlerFor(
                                // setStatus, not sendError: sendError would dispatch to /error, where a
                                // signed-in caller is refused with 403 and the path's existence shows.
                                (request, response, denied) ->
                                        response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_NOT_FOUND),
                                INTERNAL)
                        // With a single per-path handler Spring Security would use it everywhere; this keeps 403.
                        .defaultAccessDeniedHandlerFor(
                                new org.springframework.security.web.access.AccessDeniedHandlerImpl(),
                                AnyRequestMatcher.INSTANCE))
                // The web app reads the XSRF-TOKEN cookie and echoes it in a header on every change.
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers("/api/intake/c2b/**"))
                .logout(logout -> logout.logoutUrl("/api/session/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .requestCache(cache -> cache.disable());
        return http.build();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    JWKSource<SecurityContext> jwkSource(GatewayProperties properties) {
        return SigningKeys.load(properties.signingKey());
    }

    @Bean
    JwtEncoder jwtEncoder(JWKSource<SecurityContext> keys) {
        return new NimbusJwtEncoder(keys);
    }

    @Bean
    JwtDecoder jwtDecoder(JWKSource<SecurityContext> keys) {
        return NimbusJwtDecoder.withJwkSource(keys).build();
    }

    @Bean
    InternalTokens internalTokens(JwtEncoder encoder, GatewayProperties properties, Clock clock) {
        return new InternalTokens(encoder, properties.issuer(), clock);
    }

    @Bean
    AuthorizationServerSettings authorizationServerSettings(GatewayProperties properties) {
        return AuthorizationServerSettings.builder().issuer(properties.issuer()).build();
    }

    @Bean
    RegisteredClientRepository registeredClientRepository(GatewayProperties properties) {
        return new MachineClients(properties.clients());
    }

    @Bean
    OAuth2AuthorizationService authorizationService() {
        return new StatelessAuthorizations();
    }

    /** Client-credentials tokens get the same audience and a role, so services validate them like any other. */
    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> machineTokenClaims() {
        return context -> context.getClaims()
                .audience(List.of(ServiceSecurityProperties.DEFAULT_AUDIENCE))
                .claim("role", Role.SERVICE.name());
    }
}
