package com.jeffgicharu.karo.gateway.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.PostgresContainer;
import com.jeffgicharu.karo.testing.RedisContainer;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainer.class, RedisContainer.class})
class ParentSignInTest {

    static final String GUARDIAN = "254733000001";

    /** Stands in for the ledger (guardian check) and notify (SMS), recording what notify was asked to send. */
    static final List<String> smsSent = new CopyOnWriteArrayList<>();

    static final HttpServer services = start();

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + services.getAddress().getPort();
        registry.add("karo.services.ledger", () -> base);
        registry.add("karo.services.notify", () -> base);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Test
    void signsAParentInWithACodeSentToTheirPhone() throws Exception {
        Csrf csrf = csrf();
        MvcResult requested = mvc.perform(csrf.post("/api/session/otp", "{\"phone\":\"0733 000 001\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String code = json.readTree(requested.getResponse().getContentAsString())
                .get("demoCode")
                .asString();
        assertThat(smsSent).anyMatch(body -> body.contains(GUARDIAN) && body.contains(code));

        MvcResult signedIn = mvc.perform(csrf.post("/api/session/otp/verify", answer("0733000001", code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("PARENT"))
                .andExpect(jsonPath("$.user.phone").value(GUARDIAN))
                .andExpect(jsonPath("$.user.displayName").value("Esther Atieno"))
                .andReturn();

        Cookie session = signedIn.getResponse().getCookie("KARO_SESSION");
        mvc.perform(get("/api/session").cookie(session))
                .andExpect(jsonPath("$.user.role").value("PARENT"));
        mvc.perform(csrf.post("/api/session/otp/verify", answer(GUARDIAN, code)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void answersTheSameForNumbersThatBelongToNobody() throws Exception {
        Csrf csrf = csrf();
        int before = smsSent.size();

        mvc.perform(csrf.post("/api/session/otp", "{\"phone\":\"0799 999 999\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message")
                        .value("If this number belongs to a parent at a school using Karo, a code is on its way."))
                .andExpect(jsonPath("$.demoCode").doesNotExist());
        assertThat(smsSent).hasSize(before);
    }

    @Test
    void burnsTheCodeAfterTooManyWrongGuesses() throws Exception {
        Csrf csrf = csrf();
        MvcResult requested = mvc.perform(csrf.post("/api/session/otp", "{\"phone\":\"0733000002\"}"))
                .andReturn();
        String code = json.readTree(requested.getResponse().getContentAsString())
                .get("demoCode")
                .asString();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int guess = 0; guess < ParentSignIn.MAX_GUESSES; guess++) {
            mvc.perform(csrf.post("/api/session/otp/verify", answer("0733000002", wrong)))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(csrf.post("/api/session/otp/verify", answer("0733000002", code)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void limitsHowManyCodesOneNumberCanRequest() throws Exception {
        Csrf csrf = csrf();
        for (int request = 0; request < ParentSignIn.MAX_CODES_PER_PHONE; request++) {
            mvc.perform(csrf.post("/api/session/otp", "{\"phone\":\"0733000003\"}"))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(csrf.post("/api/session/otp", "{\"phone\":\"0733000003\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void rejectsNumbersThatAreNotKenyanMobiles() throws Exception {
        mvc.perform(csrf().post("/api/session/otp", "{\"phone\":\"12345\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void neverRoutesServiceToServicePathsFromOutside() throws Exception {
        Csrf csrf = csrf();
        MvcResult demo = mvc.perform(csrf.post("/api/session/demo", "{\"persona\":\"head\"}"))
                .andReturn();
        Cookie session = demo.getResponse().getCookie("KARO_SESSION");

        mvc.perform(get("/api/ledger/internal/guardians")
                        .param("phone", GUARDIAN)
                        .cookie(session))
                .andExpect(status().isForbidden());
    }

    private static String answer(String phone, String code) {
        return "{\"phone\":\"%s\",\"code\":\"%s\"}".formatted(phone, code);
    }

    private Csrf csrf() throws Exception {
        Cookie cookie =
                mvc.perform(get("/api/session")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        return new Csrf(cookie);
    }

    private record Csrf(Cookie cookie) {
        org.springframework.test.web.servlet.RequestBuilder post(String path, String body) {
            return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                    .cookie(cookie)
                    .header("X-XSRF-TOKEN", cookie.getValue())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body);
        }
    }

    @AfterAll
    static void stop() {
        services.stop(0);
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/internal/guardians", exchange -> {
                boolean known = exchange.getRequestURI().getQuery().matches("phone=25473300000[1-3]");
                String body = known ? "{\"exists\":true,\"name\":\"Esther Atieno\"}" : "{\"exists\":false}";
                respond(exchange, 200, body);
            });
            server.createContext("/internal/sms", exchange -> {
                smsSent.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                respond(exchange, 202, "{\"messageId\":\"test\"}");
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
