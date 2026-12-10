package com.jeffgicharu.karo.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jeffgicharu.karo.events.AllocationReversed;
import com.jeffgicharu.karo.events.FeeReminderRequested;
import com.jeffgicharu.karo.events.GuardianContact;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.billing.FeeReminders;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** What the ledger tells the rest of Karo when a family's account changes. */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Import({KaroContainers.class, TestTokens.Trust.class})
class AccountEventsTest {

    @Autowired
    PaymentReception reception;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Billing billing;

    @Autowired
    ReviewQueue queue;

    @Autowired
    FeeReminders reminders;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    UUID school;
    String paybill;
    UUID faith;
    UUID halima;
    UUID orphan;

    @BeforeEach
    void school() {
        school = onboarding.createSchool("Mwangaza Academy", "events-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        faith = enrol(
                "MA-2024-0031",
                "Faith Wanjiru Mwangi",
                List.of(new StudentDirectory.GuardianDetails("James Mwangi", "0700000103", "Father")));
        halima = enrol(
                "MA-2022-0219",
                "Halima Abdi",
                List.of(new StudentDirectory.GuardianDetails("Amina Abdi", "0700000104", "Mother", "sw")));
        orphan = enrol("MA-2025-0099", "No Guardian Yet", List.of());
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Nairobi"));
        billing.charge(school, faith, "Term 1 tuition", 2_900_000, today, "test");
        billing.charge(school, halima, "Term 1 tuition", 2_200_000, today, "test");
        billing.charge(school, orphan, "Term 1 tuition", 2_000_000, today, "test");
    }

    @Test
    void announcesEachPaymentAppliedWithAReceiptNumberTheNewBalanceAndWhoToTell() {
        pay("MA-2024-0031", 1_500_000);
        pay("MA-2022-0219", 2_200_000);

        var faithEvents = events(faith, PaymentAllocated.TYPE, PaymentAllocated.class);
        assertThat(faithEvents).singleElement().satisfies(e -> {
            assertThat(e.receiptNumber()).isEqualTo("RCT-000001");
            assertThat(e.schoolName()).isEqualTo("Mwangaza Academy");
            assertThat(e.studentName()).isEqualTo("Faith Wanjiru Mwangi");
            assertThat(e.amountMinor()).isEqualTo(1_500_000);
            assertThat(e.balanceAfterMinor()).isEqualTo(1_400_000);
            assertThat(e.channel()).isEqualTo(PaymentChannel.MPESA_C2B);
            assertThat(e.guardians()).containsExactly(new GuardianContact("James Mwangi", "254700000103", "en"));
        });
        assertThat(events(halima, PaymentAllocated.TYPE, PaymentAllocated.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.receiptNumber())
                            .as("numbers run on per school")
                            .isEqualTo("RCT-000002");
                    assertThat(e.balanceAfterMinor()).isZero();
                    assertThat(e.guardians())
                            .extracting(GuardianContact::language)
                            .containsExactly("sw");
                });
    }

    @Test
    void announcesAReversalWithTheBalanceRestored() {
        pay("MA-2024-0031", 1_500_000);
        UUID allocation = events(faith, PaymentAllocated.TYPE, PaymentAllocated.class)
                .getFirst()
                .allocationId();

        queue.reverseAllocation(school, allocation, "Paid for the wrong child", "staff:test");

        assertThat(events(faith, AllocationReversed.TYPE, AllocationReversed.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.allocationId()).isEqualTo(allocation);
                    assertThat(e.receiptNumber()).isEqualTo("RCT-000001");
                    assertThat(e.balanceAfterMinor()).isEqualTo(2_900_000);
                });
    }

    @Test
    void remindsOnlyFamiliesWhoOweEnoughAndHaveAGuardianOnceADay() {
        pay("MA-2022-0219", 2_200_000);
        LocalDate later = LocalDate.now(ZoneId.of("Africa/Nairobi")).plusDays(30);
        billing.charge(school, halima, "Term 2 tuition, invoiced ahead", 2_200_000, later, "test");
        billing.charge(school, faith, "Term 2 tuition, invoiced ahead", 2_900_000, later, "test");

        var run = reminders.remind(school, 1_000_000, "staff:test");

        assertThat(run.students())
                .as("Faith only: Halima has paid what is due, the third has no guardian")
                .isEqualTo(1);
        assertThat(events(faith, FeeReminderRequested.TYPE, FeeReminderRequested.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.reminderRunId()).isEqualTo(run.id());
                    assertThat(e.balanceMinor())
                            .as("only what is overdue, not next term's fees invoiced ahead")
                            .isEqualTo(2_900_000);
                    assertThat(e.paybill()).isEqualTo(paybill);
                    assertThat(e.accountReference()).isEqualTo("MA-2024-0031");
                });
        assertThat(events(orphan, FeeReminderRequested.TYPE, FeeReminderRequested.class))
                .isEmpty();
        assertThatThrownBy(() -> reminders.remind(school, 1_000_000, "staff:test"))
                .isInstanceOf(SetupRuleException.class)
                .hasMessageContaining("last 24 hours");
    }

    private <T> List<T> events(UUID student, String type, Class<T> shape) {
        return jdbc
                .sql("""
                        select payload::text from outbox_event
                        where topic = :topic and partition_key = :key and event_type = :type
                        order by position
                        """)
                .param("topic", Topics.STUDENT_ACCOUNTS)
                .param("key", student.toString())
                .param("type", type)
                .query(String.class)
                .list()
                .stream()
                .map(payload -> json.readValue(payload, shape))
                .toList();
    }

    private UUID enrol(String admission, String name, List<StudentDirectory.GuardianDetails> guardians) {
        directory.enrolOrUpdate(
                school, new StudentDirectory.Enrolment(admission, name, "Grade 6", null, guardians, List.of()));
        return jdbc.sql("select id from student where school_id = :s and admission_number = :a")
                .param("s", school)
                .param("a", admission)
                .query(UUID.class)
                .single();
    }

    private void pay(String reference, long amountMinor) {
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        UUID.randomUUID(),
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "Q" + UUID.randomUUID().toString().substring(0, 9).toUpperCase(),
                        reference,
                        amountMinor,
                        "KES",
                        Instant.now(),
                        "A PARENT",
                        null,
                        null,
                        null));
    }
}
