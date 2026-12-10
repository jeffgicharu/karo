package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.events.EventHeaders;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.messaging.OutboxRelay;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TopicReader;
import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import(KaroContainers.class)
class DarajaC2bCallbackTest {

    static final String TOKEN = "0123456789abcdef0123456789abcdef";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxRelay relay;

    @Autowired
    JsonMapper json;

    @Autowired
    KafkaConnectionDetails kafka;

    @Test
    void storesAConfirmedPaymentAndPublishesItOnce() throws Exception {
        String transId = uniqueTransId();
        String body = confirmation(transId, "1500.00", "ADM-4521", "254712345678");

        confirm(body);
        confirm(body); // Safaricom retry
        assertThat(relay.relayBatch()).as("events relayed").isEqualTo(1);

        Long stored = jdbc.sql("select count(*) from received_payment where external_reference = :id")
                .param("id", transId)
                .query(Long.class)
                .single();
        assertThat(stored).isEqualTo(1);

        Long announced = jdbc.sql("select count(*) from outbox_event where partition_key = :key")
                .param("key", "600980/" + transId)
                .query(Long.class)
                .single();
        assertThat(announced).as("one event, despite the retry").isEqualTo(1);

        var events = new TopicReader(String.join(",", kafka.getBootstrapServers()))
                .read(
                        Topics.PAYMENTS_RECEIVED,
                        record -> record.key().endsWith("/" + transId),
                        1,
                        Duration.ofSeconds(30));
        assertThat(events).hasSize(1);

        ConsumerRecord<String, String> event = events.getFirst();
        assertThat(TopicReader.header(event, EventHeaders.EVENT_TYPE)).isEqualTo("PaymentReceived");
        JsonNode payload = json.readTree(event.value());
        assertThat(payload.get("channel").asString()).isEqualTo("MPESA_C2B");
        assertThat(payload.get("collectionAccount").asString()).isEqualTo("600980");
        assertThat(payload.get("accountReference").asString()).isEqualTo("ADM-4521");
        assertThat(payload.get("amountMinor").asLong()).isEqualTo(150000);
        assertThat(payload.get("payerName").asString()).isEqualTo("Wanjiku Njeri Kamau");
        assertThat(payload.get("payerPhone").asString()).isEqualTo("254712345678");
        assertThat(payload.get("payerPhoneHash").asString()).hasSize(64);
        assertThat(payload.get("paidAt").asString()).isEqualTo("2026-01-05T05:38:45Z");
    }

    @Test
    void acceptsEveryValidationRequest() throws Exception {
        mvc.perform(post("/c2b/{token}/validate", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmation(uniqueTransId(), "10", "anything", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ResultCode").value("0"));
    }

    @Test
    void hidesTheEndpointFromRequestsWithoutTheToken() throws Exception {
        mvc.perform(post("/c2b/{token}/confirm", "ffffffffffffffffffffffffffffffff")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmation(uniqueTransId(), "10", "x", "")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsNotificationsThatCannotBeAPayment() throws Exception {
        mvc.perform(post("/c2b/{token}/confirm", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmation(uniqueTransId(), "-5", "x", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ResultCode").value("C2B00016"));
    }

    private void confirm(String body) throws Exception {
        mvc.perform(post("/c2b/{token}/confirm", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ResultCode").value("0"));
    }

    private static String uniqueTransId() {
        return "T"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase();
    }

    private static String confirmation(String transId, String amount, String billRef, String msisdn) {
        return """
                {
                  "TransactionType": "Pay Bill",
                  "TransID": "%s",
                  "TransTime": "20260105083845",
                  "TransAmount": "%s",
                  "BusinessShortCode": "600980",
                  "BillRefNumber": "%s",
                  "InvoiceNumber": "",
                  "OrgAccountBalance": "",
                  "ThirdPartyTransID": "",
                  "MSISDN": "%s",
                  "FirstName": "Wanjiku",
                  "MiddleName": "Njeri",
                  "LastName": "Kamau"
                }
                """.formatted(transId, amount, billRef, msisdn);
    }
}
