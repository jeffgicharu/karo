package com.jeffgicharu.karo.intake.adapter.in.bankfeed;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {"karo.messaging.outbox.relay-enabled=false", "karo.bank-feed.accounts=0120777888"})
@Import({KaroContainers.class, TestTokens.Trust.class})
class BankFeedPollerTest {

    /** A fake of the bank's SOAP feed: two transactions on the account, a deposit and a charge. */
    static final List<String> requests = new CopyOnWriteArrayList<>();

    static final HttpServer bank = start();

    @DynamicPropertySource
    static void bank(DynamicPropertyRegistry registry) {
        registry.add(
                "karo.bank-feed.endpoint",
                () -> "http://localhost:" + bank.getAddress().getPort() + "/ws");
    }

    @Autowired
    BankFeedPoller poller;

    @Autowired
    JdbcClient jdbc;

    @Test
    void turnsNewCreditsIntoPaymentsAndRemembersHowFarItRead() {
        assertThat(poller.pollOnce()).as("the deposit, not the charge").isEqualTo(1);
        assertThat(requests.getLast())
                .contains("AfterSequence>0<")
                .as("feed credentials are sent")
                .contains("Basic ");

        assertThat(poller.pollOnce()).isZero();
        assertThat(requests.getLast()).contains("AfterSequence>1796900000000002<");

        var payment = jdbc.sql("""
                        select channel, account_reference, amount_minor, payer_name, payer_phone
                        from received_payment where external_reference = 'HB2701060001'
                        """)
                .query((rs, n) ->
                        List.of(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getString(5)))
                .single();
        assertThat(payment).containsExactly("BANK_FEED", "MA-2022-0219", 2_200_000L, "AMINA ABDI", "254700000104");
        assertThat(poller.health(false).getStatus()).isEqualTo(Status.UNKNOWN).as("polling is disabled in this test");
    }

    @Test
    void ignoresTransactionsItHasAlreadyRecordedIfTheCursorIsLost() {
        poller.pollOnce();
        jdbc.sql("update bank_feed_cursor set last_sequence = 0").update();

        assertThat(poller.pollOnce()).isZero();
        assertThat(jdbc.sql("select count(*) from received_payment where external_reference = 'HB2701060001'")
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @AfterAll
    static void stop() {
        bank.stop(0);
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/ws", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                requests.add(
                        body + " Authorization: " + exchange.getRequestHeaders().getFirst("Authorization"));
                boolean fromStart = body.contains("AfterSequence>0<");
                String transactions = fromStart ? """
                          <hb:Transaction>
                            <hb:Sequence>1796900000000001</hb:Sequence><hb:TransactionId>HB2701060001</hb:TransactionId>
                            <hb:ValueDate>2027-01-06</hb:ValueDate><hb:Amount>22000.00</hb:Amount><hb:Currency>KES</hb:Currency>
                            <hb:CreditDebit>CR</hb:CreditDebit><hb:Narrative>CASH DEP HALIMA ABDI GRADE 8</hb:Narrative>
                            <hb:DepositorReference>MA-2022-0219</hb:DepositorReference><hb:DepositorName>AMINA ABDI</hb:DepositorName>
                            <hb:DepositorPhone>254700000104</hb:DepositorPhone>
                          </hb:Transaction>
                          <hb:Transaction>
                            <hb:Sequence>1796900000000002</hb:Sequence><hb:TransactionId>HB2701060002</hb:TransactionId>
                            <hb:ValueDate>2027-01-06</hb:ValueDate><hb:Amount>350.00</hb:Amount><hb:Currency>KES</hb:Currency>
                            <hb:CreditDebit>DR</hb:CreditDebit><hb:Narrative>LEDGER FEE</hb:Narrative>
                          </hb:Transaction>
                          """ : "";
                String envelope = """
                        <SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
                          <SOAP-ENV:Body>
                            <hb:GetTransactionsResponse xmlns:hb="urn:harambee-bank:statements:v1">
                              <hb:AccountNumber>0120777888</hb:AccountNumber>
                              %s
                              <hb:HasMore>false</hb:HasMore>
                            </hb:GetTransactionsResponse>
                          </SOAP-ENV:Body>
                        </SOAP-ENV:Envelope>
                        """.formatted(transactions);
                byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/xml; charset=utf-8");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
