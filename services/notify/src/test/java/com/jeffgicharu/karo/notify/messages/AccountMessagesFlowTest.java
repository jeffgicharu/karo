package com.jeffgicharu.karo.notify.messages;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jeffgicharu.karo.events.EventHeaders;
import com.jeffgicharu.karo.events.GuardianContact;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.notify.sms.SmsRejectedException;
import com.jeffgicharu.karo.notify.sms.SmsSender;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/** From an account event on Kafka to a text message handed to the provider. */
@SpringBootTest(properties = "karo.notify.dispatch.poll-interval=1h")
@Import({KaroContainers.class, TestTokens.Trust.class, AccountMessagesFlowTest.Fakes.class})
class AccountMessagesFlowTest {

    /** 10:00 in Nairobi, inside every sending window. */
    static final Instant MORNING = Instant.parse("2027-01-06T07:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        static final Map<String, String> delivered = new ConcurrentHashMap<>();

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(MORNING, ZoneOffset.UTC);
        }

        @Bean
        @Primary
        SmsSender recordingSender() {
            return new SmsSender() {
                @Override
                public Sent send(String to, String message) {
                    if (to.endsWith("999")) {
                        throw new SmsRejectedException("InvalidPhoneNumber (403)");
                    }
                    delivered.put(to, message);
                    return new Sent("ATPid_" + to, "KES 0.8000");
                }

                @Override
                public String provider() {
                    return "fake";
                }
            };
        }
    }

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    SmsDispatcher dispatcher;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    @BeforeEach
    void clean() {
        Fakes.delivered.clear();
    }

    @Test
    void queuesOneReceiptPerGuardianOnceAndSendsIt() throws Exception {
        UUID eventId = UUID.randomUUID();
        var event = allocated(
                new GuardianContact("James Mwangi", "254700000103", "en"),
                new GuardianContact("Amina Abdi", "254700000104", "sw"));

        publish(eventId, event);
        publish(eventId, event);
        await().atMost(Duration.ofSeconds(30)).until(() -> messagesFor(event.allocationId()) == 2);
        dispatcher.runOnce();

        assertThat(Fakes.delivered).containsOnlyKeys("254700000103", "254700000104");
        assertThat(Fakes.delivered.get("254700000104")).contains("Tumepokea KES 15,000");
        assertThat(jdbc.sql("""
                        select status, provider, provider_message_id, segments from sms_message
                        where dedupe_key like :key order by recipient_phone
                        """)
                        .param("key", "receipt:" + event.allocationId() + ":%")
                        .query((rs, n) ->
                                rs.getString(1) + " " + rs.getString(2) + " " + rs.getString(3) + " " + rs.getInt(4))
                        .list())
                .containsExactly("SENT fake ATPid_254700000103 1", "SENT fake ATPid_254700000104 1");
    }

    @Test
    void recordsAMessageTheProviderRefusesAndMovesOn() throws Exception {
        var event = allocated(
                new GuardianContact("Wrong Number", "254700000999", "en"),
                new GuardianContact("Rose Ouma", "254700000106", "sw"));

        publish(UUID.randomUUID(), event);
        await().atMost(Duration.ofSeconds(30)).until(() -> messagesFor(event.allocationId()) == 2);
        dispatcher.runOnce();

        assertThat(Fakes.delivered).containsOnlyKeys("254700000106");
        assertThat(jdbc.sql("select status, last_error from sms_message where recipient_phone = '254700000999'")
                        .query((rs, n) -> rs.getString(1) + ": " + rs.getString(2))
                        .single())
                .isEqualTo("FAILED: InvalidPhoneNumber (403)");
        assertThat(dispatcher.health(true).getDetails())
                .containsEntry("provider", "fake")
                .containsEntry("waiting", 0L);
    }

    private long messagesFor(UUID allocationId) {
        return jdbc.sql("select count(*) from sms_message where dedupe_key like :key")
                .param("key", "receipt:" + allocationId + ":%")
                .query(Long.class)
                .single();
    }

    private void publish(UUID eventId, PaymentAllocated event) throws Exception {
        var record = new ProducerRecord<String, String>(
                Topics.STUDENT_ACCOUNTS, event.studentId().toString(), json.writeValueAsString(event));
        record.headers()
                .add(EventHeaders.EVENT_ID, eventId.toString().getBytes(UTF_8))
                .add(EventHeaders.EVENT_TYPE, PaymentAllocated.TYPE.getBytes(UTF_8))
                .add(
                        EventHeaders.EVENT_VERSION,
                        String.valueOf(PaymentAllocated.VERSION).getBytes(UTF_8))
                .add(EventHeaders.OCCURRED_AT, MORNING.toString().getBytes(UTF_8));
        kafka.send(record).get();
    }

    private static PaymentAllocated allocated(GuardianContact... guardians) {
        return new PaymentAllocated(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Mwangaza Academy",
                UUID.randomUUID(),
                "MA-2024-0031",
                "Faith Wanjiru Mwangi",
                1_500_000,
                "KES",
                1_400_000,
                "RCT-000123",
                PaymentChannel.MPESA_C2B,
                "QK7ABC1234",
                MORNING,
                MORNING,
                List.of(guardians));
    }
}
