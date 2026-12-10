package com.jeffgicharu.karo.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.jeffgicharu.karo.events.EventHeaders;
import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import com.jeffgicharu.karo.ledger.domain.student.Student;
import com.jeffgicharu.karo.testing.KaroContainers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Import(KaroContainers.class)
class PaymentReceptionTest {

    @Autowired
    PaymentReception reception;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentRegistration registration;

    @Autowired
    PaymentAllocator allocator;

    @Autowired
    LedgerAccounts accounts;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    JsonMapper json;

    UUID schoolId;
    String paybill;
    Student achieng;

    @BeforeEach
    void createSchool() {
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        schoolId = onboarding.createSchool("Mwangaza Academy", "mwangaza-" + UUID.randomUUID());
        onboarding.addPaybill(schoolId, paybill);
        achieng = registration.register(schoolId, "MA-2023-0142", "Achieng Otieno", "Grade 7 East");
    }

    @Test
    void appliesAPaymentToTheStudentWhoseAdmissionNumberWasTyped() {
        receive(payment("ma 2023-0142", 1_500_000));

        assertThat(balance(achieng.receivableAccountId()))
                .as("student is in credit")
                .isEqualTo(-1_500_000);
        assertThat(balance(ChartOfAccounts.MPESA_CLEARING)).isEqualTo(1_500_000);
        assertThat(balance(ChartOfAccounts.UNAPPLIED_RECEIPTS)).isZero();
        assertThat(statusOfLatestPayment()).isEqualTo("MATCHED");
        assertThat(jdbc.sql("select method || ':' || decided_by from payment_allocation where student_id = :id")
                        .param("id", achieng.id())
                        .query(String.class)
                        .single())
                .isEqualTo("EXACT_REFERENCE:system:matching");
    }

    @Test
    void holdsAPaymentWithAnUnknownReferenceAsUnapplied() {
        receive(payment("FEES", 800_000));

        assertThat(statusOfLatestPayment()).isEqualTo("UNMATCHED");
        assertThat(balance(ChartOfAccounts.MPESA_CLEARING)).isEqualTo(800_000);
        assertThat(balance(ChartOfAccounts.UNAPPLIED_RECEIPTS))
                .as("credit balance on the liability")
                .isEqualTo(-800_000);
        assertThat(balance(achieng.receivableAccountId())).isZero();
    }

    @Test
    void parksPaymentsIntoAccountsNoSchoolOwns() {
        PaymentReceived stray = new PaymentReceived(
                UUID.randomUUID(),
                PaymentChannel.MPESA_C2B,
                "999999",
                uniqueReference(),
                "MA-2023-0142",
                100_000,
                "KES",
                Instant.now(),
                "Unknown Payer",
                null,
                null,
                null);

        reception.receive(UUID.randomUUID(), stray);

        assertThat(jdbc.sql("select status from payment where id = :id")
                        .param("id", stray.paymentId())
                        .query(String.class)
                        .single())
                .isEqualTo("UNROUTED");
        assertThat(jdbc.sql("select count(*) from journal_entry where source_id = :id")
                        .param("id", stray.paymentId())
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void appliesARedeliveredEventOnlyOnce() {
        PaymentReceived payment = payment("MA-2023-0142", 500_000);
        UUID eventId = UUID.randomUUID();

        reception.receive(eventId, payment);
        reception.receive(eventId, payment);
        reception.receive(UUID.randomUUID(), payment); // same payment re-announced under a new event ID

        assertThat(balance(achieng.receivableAccountId())).isEqualTo(-500_000);
        assertThat(balance(ChartOfAccounts.MPESA_CLEARING)).isEqualTo(500_000);
    }

    @Test
    void consumesPaymentsFromKafka() {
        PaymentReceived payment = payment("MA-2023-0142", 250_000);
        var record = new ProducerRecord<>(
                Topics.PAYMENTS_RECEIVED,
                paybill + "/" + payment.externalReference(),
                json.writeValueAsString(payment));
        record.headers()
                .add(EventHeaders.EVENT_ID, bytes(UUID.randomUUID().toString()))
                .add(EventHeaders.EVENT_TYPE, bytes(PaymentReceived.TYPE))
                .add(EventHeaders.EVENT_VERSION, bytes("1"))
                .add(EventHeaders.OCCURRED_AT, bytes(Instant.now().toString()));

        kafka.send(record);

        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(
                        () -> assertThat(balance(achieng.receivableAccountId())).isEqualTo(-250_000));
    }

    @Test
    void refusesToApplyOneSchoolsMoneyToAnotherSchoolsStudent() {
        PaymentReceived payment = payment("FEES", 300_000);
        receive(payment);
        UUID otherSchool = onboarding.createSchool("Baraka Hills School", "baraka-" + UUID.randomUUID());
        Student outsider = registration.register(otherSchool, "BH-001", "Otieno Baraka", "Form 1");

        assertThatThrownBy(() -> allocator.allocate(new PaymentAllocator.AllocationRequest(
                        schoolId,
                        payment.paymentId(),
                        outsider.id(),
                        300_000,
                        AllocationMethod.MANUAL,
                        null,
                        "test",
                        "bursar")))
                .isInstanceOf(AllocationRejectedException.class);
        assertThatThrownBy(() -> allocator.allocate(new PaymentAllocator.AllocationRequest(
                        otherSchool,
                        payment.paymentId(),
                        outsider.id(),
                        300_000,
                        AllocationMethod.MANUAL,
                        null,
                        "test",
                        "bursar")))
                .isInstanceOf(AllocationRejectedException.class);
    }

    @Test
    void refusesToAllocateMoreThanIsLeftOnAPayment() {
        PaymentReceived payment = payment("FEES", 300_000);
        receive(payment);
        var request = new PaymentAllocator.AllocationRequest(
                schoolId,
                payment.paymentId(),
                achieng.id(),
                200_000,
                AllocationMethod.MANUAL,
                null,
                "Sibling split",
                "bursar");

        allocator.allocate(request);

        assertThat(statusOfLatestPayment()).isEqualTo("PARTIALLY_ALLOCATED");
        assertThatThrownBy(() -> allocator.allocate(request)).isInstanceOf(AllocationRejectedException.class);
    }

    @Test
    void neverLetsJournalHistoryBeEdited() {
        receive(payment("MA-2023-0142", 100_000));

        assertThatThrownBy(() -> jdbc.sql("update journal_line set amount_minor = 1 where ledger_account_id = :id")
                        .param("id", achieng.receivableAccountId())
                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.sql("delete from journal_entry where school_id = :id")
                        .param("id", schoolId)
                        .update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void rejectsAnUnbalancedEntryAtCommitEvenIfTheApplicationIsBypassed() {
        UUID entryId = UUID.randomUUID();
        UUID cash = accounts.idOf(schoolId, ChartOfAccounts.MPESA_CLEARING);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
                    jdbc.sql("""
                                    insert into journal_entry (id, school_id, entry_type, description, effective_at, recorded_by)
                                    values (:id, :schoolId, 'RECEIPT', 'one-sided', now(), 'test')
                                    """)
                            .param("id", entryId)
                            .param("schoolId", schoolId)
                            .update();
                    jdbc.sql("""
                                    insert into journal_line (entry_id, ledger_account_id, side, amount_minor, balance_after_minor)
                                    values (:id, :account, 'D', 100, 100)
                                    """).param("id", entryId).param("account", cash).update();
                }))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("does not balance");
    }

    private void receive(PaymentReceived payment) {
        reception.receive(UUID.randomUUID(), payment);
    }

    private PaymentReceived payment(String reference, long amountMinor) {
        return new PaymentReceived(
                UUID.randomUUID(),
                PaymentChannel.MPESA_C2B,
                paybill,
                uniqueReference(),
                reference,
                amountMinor,
                "KES",
                Instant.parse("2026-01-05T05:38:45Z"),
                "Grace Otieno",
                "254712345678",
                null,
                null);
    }

    private long balance(ChartOfAccounts account) {
        return balance(accounts.idOf(schoolId, account));
    }

    private long balance(UUID ledgerAccountId) {
        return accounts.balanceOf(schoolId, ledgerAccountId);
    }

    private String statusOfLatestPayment() {
        return jdbc.sql("select status from payment where school_id = :id order by received_at desc limit 1")
                .param("id", schoolId)
                .query(String.class)
                .single();
    }

    private static String uniqueReference() {
        return "T"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase();
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
