package com.jeffgicharu.karo.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.PostgresContainer;
import com.jeffgicharu.karo.testing.RedisContainer;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainer.class, RedisContainer.class})
class ForwardIdentityTest {

    /** Stands in for the ledger and records the headers it receives. */
    static final Map<String, String> received = new ConcurrentHashMap<>();

    static final HttpServer ledger = start();

    @DynamicPropertySource
    static void ledger(DynamicPropertyRegistry registry) {
        registry.add(
                "karo.services.ledger",
                () -> "http://localhost:" + ledger.getAddress().getPort());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtDecoder keys;

    @Test
    void forwardsASignedTokenForTheSessionUserAndNothingElse() throws Exception {
        Cookie session = signInAsDemoBursar();

        mvc.perform(get("/api/ledger/students").cookie(session).header("Authorization", "Bearer forged-by-the-browser"))
                .andExpect(status().isOk());

        assertThat(received.get("path")).isEqualTo("/students");
        assertThat(received.get("cookie"))
                .as("the session cookie stays at the gateway")
                .isEmpty();
        String authorization = received.get("authorization");
        assertThat(authorization).startsWith("Bearer ").doesNotContain("forged");

        Jwt token = keys.decode(authorization.substring("Bearer ".length()));
        assertThat(token.getClaimAsString("role")).isEqualTo("BURSAR");
        assertThat(token.getClaimAsString("school_id")).isEqualTo("e01a0289-c0aa-4a64-baa3-51eb72aadfec");
        assertThat(token.getClaimAsString("name")).isEqualTo("Peter Otieno");
        assertThat(token.getAudience()).containsExactly("karo-services");
        assertThat(token.getExpiresAt()).isBefore(token.getIssuedAt().plusSeconds(301));
    }

    @Test
    void neverForwardsAnInternalPathAndAnswersAsIfItDidNotExist() throws Exception {
        received.clear();
        Cookie session = signInAsDemoBursar();

        mvc.perform(get("/api/ledger/internal/demo/balances")).andExpect(status().isNotFound());
        mvc.perform(get("/api/ledger/internal/demo/balances").cookie(session)).andExpect(status().isNotFound());
        mvc.perform(get("/api/ledger/internal/guardians").cookie(session).param("phone", "254700000103"))
                .andExpect(status().isNotFound());

        assertThat(received).as("nothing reached the ledger").doesNotContainKey("path");
    }

    @Test
    void publishesTheKeysServicesVerifyTokensWith() throws Exception {
        mvc.perform(get("/oauth2/jwks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());
    }

    private Cookie signInAsDemoBursar() throws Exception {
        MvcResult start = mvc.perform(get("/api/session")).andReturn();
        Cookie csrf = start.getResponse().getCookie("XSRF-TOKEN");
        MvcResult login = mvc.perform(post("/api/session/demo")
                        .cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"persona\":\"bursar\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return login.getResponse().getCookie("KARO_SESSION");
    }

    @AfterAll
    static void stop() {
        ledger.stop(0);
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                received.put("path", exchange.getRequestURI().getPath());
                received.put(
                        "authorization",
                        String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
                String cookie = exchange.getRequestHeaders().getFirst("Cookie");
                received.put("cookie", cookie == null ? "" : cookie);
                byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
