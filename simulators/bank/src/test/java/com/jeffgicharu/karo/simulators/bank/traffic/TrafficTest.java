package com.jeffgicharu.karo.simulators.bank.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.simulators.bank.TransactionStore;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class TrafficTest {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";

    private HttpServer intake;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startIntake() throws IOException {
        intake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        intake.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] reply = "{\"ResultCode\":\"0\",\"ResultDesc\":\"Accepted\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        intake.start();
    }

    @AfterEach
    void stopIntake() {
        intake.stop(0);
    }

    @Test
    void aFamilyPaymentLooksLikeSafaricomsAndGoesThroughValidationThenConfirmation() throws Exception {
        Traffic traffic = traffic(at(10, 15), 120.0, 0.0);

        traffic.tick();

        assertThat(requests).containsExactly("/c2b/" + TOKEN + "/validate", "/c2b/" + TOKEN + "/confirm");
        var payment = JsonMapper.builder().build().readTree(bodies.get(1));
        assertThat(payment.get("BusinessShortCode").asString()).isEqualTo("600984");
        assertThat(payment.get("TransTime").asString()).isEqualTo("20261210101500");
        assertThat(payment.get("TransAmount").asString()).matches("\\d+\\.00");
        assertThat(payment.get("TransID").asString()).matches("U[A-Z0-9]{9}");
        assertThat(payment.get("MSISDN").asString())
                .as("Daraja version 2 sends the payer's number hashed")
                .matches("[0-9a-f]{64}");
    }

    @Test
    void nothingIsPaidBeforeTheDayOpensOrAfterItCloses() {
        traffic(at(6, 59), 120.0, 840.0).tick();
        traffic(at(20, 0), 120.0, 840.0).tick();

        assertThat(requests).isEmpty();
    }

    @Test
    void depositsAreMadeAtTheBankOnlyWhileTheBranchIsOpen() {
        var store = new TransactionStore(Clock.systemUTC());
        traffic(at(8, 30), 0.0, 840.0, store).tick();
        assertThat(store.isEmpty(Traffic.DEMO_ACCOUNT)).isTrue();

        traffic(at(11, 0), 0.0, 840.0, store).tick();
        assertThat(store.isEmpty(Traffic.DEMO_ACCOUNT)).isFalse();
        assertThat(requests).isEmpty();
    }

    @Test
    void theHashIsOfTheNumberInTheFormSafaricomUses() {
        // Worked out independently: printf 254700000103 | sha256sum
        assertThat(PaymentMaker.sha256("254700000103"))
                .isEqualTo("31b14c2c0250f0148e5e3397f94ce058f58fa12ed3de95f7dd673cd4d72bac38");
    }

    private Traffic traffic(Clock clock, double paymentsPerHour, double depositsPerDay) {
        return traffic(clock, paymentsPerHour, depositsPerDay, new TransactionStore(clock));
    }

    private Traffic traffic(Clock clock, double paymentsPerHour, double depositsPerDay, TransactionStore store) {
        var properties = new TrafficProperties(
                true,
                URI.create("http://127.0.0.1:" + intake.getAddress().getPort()),
                TOKEN,
                "600984",
                paymentsPerHour,
                depositsPerDay,
                LocalTime.of(7, 0),
                LocalTime.of(20, 0),
                NAIROBI);
        var random = new Random(7);
        var payments = new PaymentMaker(random, clock, NAIROBI, "600984");
        var callbacks = new IntakeCallbacks(RestClient.builder(), properties);
        return new Traffic(properties, callbacks, store, payments, random, clock, new SimpleMeterRegistry());
    }

    private static Clock at(int hour, int minute) {
        return Clock.fixed(
                ZonedDateTime.of(2026, 12, 10, hour, minute, 0, 0, NAIROBI).toInstant(), NAIROBI);
    }
}
