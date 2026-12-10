package com.jeffgicharu.karo.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.PostgresContainer;
import com.jeffgicharu.karo.testing.RedisContainer;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainer.class, RedisContainer.class})
class StatusEndpointTest {

    static final HttpServer healthyIntake = start();

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        // A list is bound from one property source as a whole, so every entry is given in full here.
        String intake = "http://localhost:" + healthyIntake.getAddress().getPort();
        service(registry, 0, "intake", intake);
        // Nothing listens on port 9 (discard); the check must fail fast and report the service down.
        service(registry, 1, "ledger", "http://localhost:9");
        service(registry, 2, "notify", "http://localhost:9");
    }

    private static void service(DynamicPropertyRegistry registry, int index, String id, String baseUrl) {
        String prefix = "karo.status.services[" + index + "].";
        registry.add(prefix + "id", () -> id);
        registry.add(prefix + "name", () -> id);
        registry.add(prefix + "health-url", () -> baseUrl + "/actuator/health");
    }

    @Autowired
    MockMvc mvc;

    @Test
    void reportsEachComponentAndAnOverallState() throws Exception {
        mvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("degraded"))
                .andExpect(jsonPath("$.components[?(@.id == 'gateway')].status").value("up"))
                .andExpect(jsonPath("$.components[?(@.id == 'intake')].status").value("up"))
                .andExpect(jsonPath("$.components[?(@.id == 'ledger')].status").value("down"))
                .andExpect(
                        jsonPath("$.components[?(@.id == 'streaming')].status").value("up"))
                .andExpect(
                        jsonPath("$.components[?(@.id == 'database')].status").value("down"))
                .andExpect(jsonPath("$.components[?(@.id == 'mpesa')].status").value("unknown"));
    }

    @Test
    void doesNotExposeInternalActuatorEndpointsThroughTheIntakeRoute() throws Exception {
        mvc.perform(get("/api/intake/actuator/health")).andExpect(status().is4xxClientError());
    }

    @AfterAll
    static void stop() {
        healthyIntake.stop(0);
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/actuator/health", exchange -> {
                byte[] body = """
                        {"status":"UP","components":{"db":{"status":"UP"},"kafka":{"status":"UP"},"daraja":{"status":"UNKNOWN"}}}
                        """.getBytes(StandardCharsets.UTF_8);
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
