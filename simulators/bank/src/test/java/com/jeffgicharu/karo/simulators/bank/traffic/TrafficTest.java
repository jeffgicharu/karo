package com.jeffgicharu.karo.simulators.bank.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.simulators.bank.TransactionStore;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TrafficTest {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> confirmations = new CopyOnWriteArrayList<>();
    private volatile String balances = "[]";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/demo/balances", exchange -> reply(exchange, balances));
        server.createContext("/c2b/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requests.add(path);
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (path.endsWith("/confirm")) {
                confirmations.add(body);
            }
            reply(exchange, "{\"ResultCode\":\"0\",\"ResultDesc\":\"Accepted\"}");
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aPaymentLooksLikeSafaricomsAndGoesThroughValidationThenConfirmation() throws Exception {
        balances = owing("MA-2023-0142", 1_000_000);

        traffic(at(10, 15), "http://127.0.0.1:" + port()).pay();

        assertThat(requests).containsExactly("/c2b/" + TOKEN + "/validate", "/c2b/" + TOKEN + "/confirm");
        JsonNode payment = JSON.readTree(confirmations.getFirst());
        assertThat(payment.get("BusinessShortCode").asString()).isEqualTo("600984");
        assertThat(payment.get("TransTime").asString()).isEqualTo("20261210101500");
        assertThat(payment.get("TransAmount").asString()).matches("\\d+\\.00");
        assertThat(payment.get("TransID").asString()).matches("U[A-Z0-9]{9}");
        assertThat(payment.get("MSISDN").asString())
                .as("Grace Otieno's number, hashed as Daraja's version 2 sends it")
                .isEqualTo(PaymentMaker.sha256("254700000101"));
    }

    @Test
    void paysOnlyForFamiliesWhoOweAndStopsOnceTheyAreClear() throws Exception {
        balances = owing("MA-2023-0142", 1_000_000);
        Traffic traffic = traffic(at(10, 15), "http://127.0.0.1:" + port());

        for (int i = 0; i < 40; i++) {
            traffic.pay();
        }

        assertThat(confirmations).isNotEmpty().hasSizeLessThan(40);
        long paid = 0;
        for (String body : confirmations) {
            JsonNode payment = JSON.readTree(body);
            assertThat(payment.get("MSISDN").asString()).isEqualTo(PaymentMaker.sha256("254700000101"));
            paid += new BigDecimal(payment.get("TransAmount").asString())
                    .movePointRight(2)
                    .longValueExact();
        }
        assertThat(paid)
                .as("the balance, and at most a small overpayment on the last payment")
                .isBetween(1_000_000L, 1_200_000L);
    }

    @Test
    void paysNothingWhenTheLedgerCannotSayWhoOwes() {
        traffic(at(10, 15), "http://127.0.0.1:1").pay();

        assertThat(requests).isEmpty();
    }

    @Test
    void amountsAreMostlyInstalmentsSometimesTheBalanceAndRarelyALittleOver() {
        var maker = new PaymentMaker(new Random(11), Clock.systemUTC(), NAIROBI, "600984", 0);
        int instalments = 0;
        int exact = 0;
        int over = 0;
        for (int i = 0; i < 2_000; i++) {
            long amount = maker.amount(2_000_000);
            assertThat(amount % 10_000).as("whole hundreds of shillings").isZero();
            if (amount < 2_000_000) {
                assertThat(amount).isBetween(500_000L, 1_200_000L);
                instalments++;
            } else if (amount == 2_000_000) {
                exact++;
            } else {
                assertThat(amount).isBetween(2_050_000L, 2_200_000L);
                over++;
            }
        }
        assertThat(instalments).isBetween(1_250, 1_450);
        assertThat(exact).isBetween(450, 650);
        assertThat(over).isBetween(40, 130);
        assertThat(maker.amount(30_000))
                .as("a small balance is cleared in one go")
                .isEqualTo(30_000);
    }

    @Test
    void aSchoolOfFortyEightSeesADozenOrSoPaymentsAndMoreWhenFeesFallDue() {
        var plan = new DayPlan(14);

        assertThat(plan.expected(LocalDate.of(2026, 10, 14)))
                .as("a Wednesday mid-term")
                .isEqualTo(14);
        assertThat(plan.expected(LocalDate.of(2027, 1, 5)))
                .as("the day Term 1 starts and fees fall due")
                .isEqualTo(28);
        assertThat(plan.expected(LocalDate.of(2026, 12, 2)))
                .as("a Wednesday in the long holiday")
                .isCloseTo(8.4, org.assertj.core.data.Offset.offset(0.01));
        assertThat(plan.expected(LocalDate.of(2026, 10, 18)))
                .as("a Sunday")
                .isCloseTo(4.2, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void aDaysChancesAddUpToItsExpectedPayments() {
        var plan = new DayPlan(14);
        LocalDate day = LocalDate.of(2026, 10, 14);
        double sum = 0;
        double ticksPerHour = 3600.0 / Traffic.TICK_SECONDS;
        double weight = DayPlan.weightOfDay(LocalTime.of(7, 0), LocalTime.of(20, 0));
        for (LocalTime t = LocalTime.of(7, 0);
                t.isBefore(LocalTime.of(20, 0));
                t = t.plusSeconds(Traffic.TICK_SECONDS)) {
            sum += plan.expected(day) * DayPlan.hourWeight(t) / (weight * ticksPerHour);
        }
        assertThat(sum).isCloseTo(14, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void depositsAreMadeAtTheBankOnlyWhileTheBranchIsOpen() {
        balances = owing("MA-2023-0142", 1_000_000);
        var store = new TransactionStore(Clock.systemUTC());
        traffic(at(8, 30), "http://127.0.0.1:" + port(), store, 0.0, 1_000_000.0)
                .tick();
        assertThat(store.isEmpty(Traffic.DEMO_ACCOUNT)).isTrue();

        traffic(at(11, 0), "http://127.0.0.1:" + port(), store, 0.0, 1_000_000.0)
                .tick();
        assertThat(store.isEmpty(Traffic.DEMO_ACCOUNT)).isFalse();
        assertThat(requests).isEmpty();
    }

    @Test
    void nothingHappensBeforeTheDayOpensOrAfterItCloses() {
        balances = owing("MA-2023-0142", 1_000_000);
        var store = new TransactionStore(Clock.systemUTC());
        traffic(at(6, 59), "http://127.0.0.1:" + port(), store, 1_000_000.0, 1_000_000.0)
                .tick();
        traffic(at(20, 0), "http://127.0.0.1:" + port(), store, 1_000_000.0, 1_000_000.0)
                .tick();

        assertThat(requests).isEmpty();
        assertThat(store.isEmpty(Traffic.DEMO_ACCOUNT)).isTrue();
    }

    private Traffic traffic(Clock clock, String ledger) {
        return traffic(clock, ledger, new TransactionStore(clock), 14.0, 3.0);
    }

    private Traffic traffic(Clock clock, String ledger, TransactionStore store, double perDay, double perWeek) {
        var properties = new TrafficProperties(
                true,
                URI.create("http://127.0.0.1:" + port()),
                URI.create(ledger),
                TOKEN,
                "600984",
                perDay,
                perWeek,
                LocalTime.of(7, 0),
                LocalTime.of(20, 0),
                NAIROBI);
        var random = new Random(7);
        return new Traffic(
                properties,
                new IntakeCallbacks(RestClient.builder(), properties),
                new LedgerBalances(RestClient.builder(), properties, clock),
                store,
                new PaymentMaker(random, clock, NAIROBI, "600984", 0),
                random,
                clock,
                new SimpleMeterRegistry());
    }

    private int port() {
        return server.getAddress().getPort();
    }

    private static String owing(String admission, long balance) {
        return "[{\"admissionNumber\":\"" + admission + "\",\"guardianPhoneHash\":\"x\",\"balanceMinor\":" + balance
                + "},{\"admissionNumber\":\"MA-2023-0157\",\"guardianPhoneHash\":\"y\",\"balanceMinor\":0},"
                + "{\"admissionNumber\":\"MA-2022-0219\",\"guardianPhoneHash\":\"z\",\"balanceMinor\":-200000}]";
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static Clock at(int hour, int minute) {
        return Clock.fixed(
                ZonedDateTime.of(2026, 12, 10, hour, minute, 0, 0, NAIROBI).toInstant(), NAIROBI);
    }
}
