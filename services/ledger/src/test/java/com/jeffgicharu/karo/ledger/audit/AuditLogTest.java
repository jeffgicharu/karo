package com.jeffgicharu.karo.ledger.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.billing.FeeReminders;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.security.KaroPrincipal;
import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Import({KaroContainers.class, TestTokens.Trust.class})
class AuditLogTest {

    @Autowired
    AuditLog log;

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

    UUID school;
    String paybill;
    UUID faith;

    @BeforeEach
    void school() {
        school = onboarding.createSchool("Mwangaza Academy", "audit-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        "MA-2024-0031",
                        "Faith Wanjiru Mwangi",
                        "Grade 6",
                        null,
                        List.of(new StudentDirectory.GuardianDetails("James Mwangi", "0700000103", "Father")),
                        List.of()));
        faith = jdbc.sql("select id from student where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void recordsWhoDidWhatInPlainWordsNewestFirst() {
        billing.charge(school, faith, "Term 1 tuition", 2_900_000, "staff:peter");
        pay("MA-2024-0031", 1_500_000);
        signIn("staff:peter", "Peter Otieno");
        UUID allocation = jdbc.sql("select id from payment_allocation where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();
        queue.reverseAllocation(school, allocation, "Paid for the wrong child", "staff:peter");

        var entries = log.entries(school, AuditLog.Filter.NONE, 0, 10).items();

        assertThat(entries)
                .extracting(e -> e.action() + " by " + e.actorName() + ": " + e.summary())
                .containsExactly(
                        "ALLOCATION_REVERSED by Peter Otieno: KES 15,000 taken back from Faith Wanjiru Mwangi"
                                + " (MA-2024-0031): Paid for the wrong child",
                        "PAYMENT_ALLOCATED by Automatic matching: KES 15,000 of payment QK7ABC1234 applied to"
                                + " Faith Wanjiru Mwangi (MA-2024-0031), receipt RCT-000001",
                        "CHARGE_ADDED by staff:peter: KES 29,000 charged to Faith Wanjiru Mwangi (MA-2024-0031):"
                                + " Term 1 tuition",
                        "STUDENT_ENROLLED by Karo: Enrolled Faith Wanjiru Mwangi (MA-2024-0031)");
    }

    @Test
    void filtersByActionAndTextAndPages() {
        billing.charge(school, faith, "Trip to Hell's Gate", 350_000, "staff:peter");
        billing.charge(school, faith, "Lost library book", 80_000, "staff:peter");
        reminders.remind(school, 100_000, "staff:peter");

        assertThat(log.entries(school, new AuditLog.Filter(AuditAction.CHARGE_ADDED, null, null, null), 0, 10)
                        .total())
                .isEqualTo(2);
        assertThat(log.entries(school, new AuditLog.Filter(null, null, null, "library"), 0, 10)
                        .items())
                .singleElement()
                .satisfies(e -> assertThat(e.summary()).contains("Lost library book"));
        var firstPage = log.entries(school, AuditLog.Filter.NONE, 0, 2);
        assertThat(firstPage.items()).hasSize(2);
        assertThat(firstPage.total()).isEqualTo(4);
        assertThat(firstPage.items().getFirst().action()).isEqualTo(AuditAction.REMINDERS_REQUESTED);
        assertThat(log.entries(UUID.randomUUID(), AuditLog.Filter.NONE, 0, 10).total())
                .as("another school sees nothing")
                .isZero();
    }

    @Autowired
    AuditTrail trail;

    @Autowired
    org.springframework.transaction.support.TransactionTemplate transactions;

    @Test
    void keepsEntriesFromOneMomentInTheOrderTheyHappened() {
        transactions.executeWithoutResult(status -> {
            for (String step : List.of("first", "second", "third")) {
                trail.record(school, AuditAction.CHARGE_ADDED, "STUDENT", faith, step, null, "staff:test");
            }
        });

        assertThat(log.entries(school, new AuditLog.Filter(AuditAction.CHARGE_ADDED, null, null, null), 0, 10)
                        .items())
                .extracting(AuditLog.Entry::summary)
                .containsExactly("third", "second", "first");
    }

    @Test
    void cannotBeEditedOrDeleted() {
        assertThatThrownBy(() -> jdbc.sql("update audit_event set summary = 'nothing happened' where school_id = :s")
                        .param("s", school)
                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("delete from audit_event where school_id = :s")
                        .param("s", school)
                        .update())
                .isInstanceOf(DataAccessException.class);
    }

    private void signIn(String subject, String name) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        new KaroPrincipal(subject, Role.BURSAR, school, name, null), null, List.of()));
    }

    private void pay(String reference, long amountMinor) {
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        UUID.randomUUID(),
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "QK7ABC1234",
                        reference,
                        amountMinor,
                        "KES",
                        Instant.now(),
                        "JAMES MWANGI",
                        null,
                        null,
                        null));
    }
}
