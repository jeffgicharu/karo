package com.jeffgicharu.karo.intake.adapter.out.daraja;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.intake.adapter.in.mpesa.DarajaProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;
import org.springframework.web.client.RestClient;

class DarajaRegistrationTest {

    static final String TOKEN = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718";

    final List<String> registrations = new CopyOnWriteArrayList<>();
    final AtomicInteger tokenRequests = new AtomicInteger();
    volatile String registerAnswer =
            "{\"OriginatorCoversationID\":\"x\",\"ResponseCode\":\"0\",\"ResponseDescription\":\"Success\"}";
    volatile int registerStatus = 200;
    HttpServer daraja;

    @AfterEach
    void stop() {
        if (daraja != null) {
            daraja.stop(0);
        }
    }

    @Test
    void registersBothCallbackUrlsForThePaybill() throws Exception {
        DarajaRegistration registration = registration(startDaraja());

        var outcome = registration.register();

        assertThat(outcome.state()).isEqualTo(DarajaRegistration.State.REGISTERED);
        assertThat(registrations)
                .singleElement()
                .as("version 1 succeeded, so no second attempt")
                .satisfies(body -> assertThat(body)
                        .contains("\"ShortCode\":\"600984\"")
                        .contains("\"ResponseType\":\"Completed\"")
                        .contains("\"ConfirmationURL\":\"https://karo.jeffgicharu.com/api/intake/c2b/" + TOKEN
                                + "/confirm\"")
                        .contains("\"ValidationURL\":\"https://karo.jeffgicharu.com/api/intake/c2b/" + TOKEN
                                + "/validate\""));
        assertThat(registration.health(true).getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void reusesTheAccessTokenUntilItNearlyExpires() throws Exception {
        DarajaRegistration registration = registration(startDaraja());

        registration.register();
        registration.register();

        assertThat(tokenRequests).hasValue(1);
    }

    @Test
    void reportsARejectionWithDarajasErrorCodeWithoutGoingDown() throws Exception {
        registerStatus = 400;
        registerAnswer =
                "{\"requestId\":\"1\",\"errorCode\":\"400.003.02\",\"errorMessage\":\"Bad Request - Invalid ShortCode\"}";
        DarajaRegistration registration = registration(startDaraja());

        var outcome = registration.register();
        var health = registration.health(true);

        assertThat(outcome.state()).isEqualTo(DarajaRegistration.State.REJECTED);
        assertThat(outcome.code()).isEqualTo("400.003.02");
        assertThat(outcome.description()).isEqualTo("Bad Request - Invalid ShortCode");
        assertThat(health.getStatus()).isEqualTo(Status.UNKNOWN);
        assertThat(health.getDetails()).containsEntry("state", DarajaRegistration.State.REJECTED);
    }

    @Test
    void readsDarajasPrettyPrintedErrorBodiesAndSaysWhenTheSandboxIsDown() throws Exception {
        registerStatus = 500;
        registerAnswer = """
                {
                    "requestId":"4e7d-425c-aa3e-9b62f1dcf8a23228358",
                    "errorCode": "500.003.1001",
                    "errorMessage": "Service is currently unreachable. Please try again later."
                }
                """;
        DarajaRegistration registration = registration(startDaraja());

        var outcome = registration.register();

        assertThat(outcome.code()).isEqualTo("500.003.1001");
        assertThat(outcome.description()).isEqualTo("Service is currently unreachable. Please try again later.");
        assertThat(registration.health(true).getStatus().getCode()).isEqualTo("SANDBOX_UNAVAILABLE");
        assertThat(registrations)
                .as("version 1, then version 2 of the endpoint")
                .hasSize(2);
    }

    @Test
    void reportsDarajaAsUnreachableWhenItDoesNotAnswer() {
        DarajaRegistration registration = registration(URI.create("http://localhost:9"));

        assertThat(registration.register().state()).isEqualTo(DarajaRegistration.State.UNREACHABLE);
        assertThat(registration.health(true).getStatus()).isEqualTo(Status.UNKNOWN);
    }

    @Test
    void neverPutsWordsDarajaBansIntoTheCallbackUrls() {
        DarajaProperties properties = properties(URI.create("http://localhost"));
        for (URI url : List.of(properties.confirmationUrl(), properties.validationUrl())) {
            String lower = url.toString().toLowerCase(Locale.ROOT);
            assertThat(List.of("mpesa", "m-pesa", "safaricom", "exe", "exec", "cmd", "sql", "query"))
                    .noneMatch(lower::contains);
        }
    }

    private DarajaRegistration registration(URI darajaUrl) {
        DarajaProperties properties = properties(darajaUrl);
        return new DarajaRegistration(
                new DarajaClient(RestClient.builder(), properties, Clock.systemUTC()), properties);
    }

    private static DarajaProperties properties(URI darajaUrl) {
        return new DarajaProperties(
                TOKEN,
                darajaUrl,
                "key",
                "secret",
                "600984",
                URI.create("https://karo.jeffgicharu.com/api/intake"),
                true);
    }

    private URI startDaraja() throws IOException {
        daraja = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        daraja.createContext("/oauth/v1/generate", exchange -> {
            tokenRequests.incrementAndGet();
            boolean basic = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))
                    .startsWith("Basic ");
            respond(exchange, basic ? 200 : 401, "{\"access_token\":\"sandbox-token\",\"expires_in\":\"3599\"}");
        });
        daraja.createContext("/mpesa/c2b/", exchange -> {
            registrations.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, registerStatus, registerAnswer);
        });
        daraja.start();
        return URI.create("http://localhost:" + daraja.getAddress().getPort());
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
