package com.jeffgicharu.karo.ledger.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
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

/**
 * Fees are owed from the day they are invoiced but overdue only after their due date. Next term's fees,
 * invoiced a month ahead, must not appear as arrears, age in the ageing report, or be chased by reminders.
 */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@Import(KaroContainers.class)
class DueDatesTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Africa/Nairobi"));

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Billing billing;

    @Autowired
    PaymentReception reception;

    @Autowired
    Reports reports;

    @Autowired
    JdbcClient jdbc;

    UUID school;
    String paybill;
    UUID achieng;
    UUID brian;

    @BeforeEach
    void school() {
        school = onboarding.createSchool("Mwangaza Academy", "due-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        achieng = enrol("MA-2023-0142", "Achieng Otieno");
        brian = enrol("MA-2023-0157", "Brian Kiprotich");
        // Achieng still owes last term's fees, due 40 days ago; both have next term's, due in 20 days.
        billing.charge(school, achieng, "Term 3 fees", 1_000_000, TODAY.minusDays(40), "staff:test");
        billing.charge(school, achieng, "Term 1 fees", 2_000_000, TODAY.plusDays(20), "staff:test");
        billing.charge(school, brian, "Term 1 fees", 2_000_000, TODAY.plusDays(20), "staff:test");
    }

    @Test
    void onlyFeesPastTheirDueDateAreArrears() {
        var arrears = reports.arrears(school, null, null, 0, 25);

        assertThat(arrears.items())
                .as("Brian owes next term's fees, but nothing is overdue")
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.studentId()).isEqualTo(achieng);
                    assertThat(row.overdueMinor()).isEqualTo(1_000_000);
                    assertThat(row.balanceMinor()).isEqualTo(3_000_000);
                    assertThat(row.oldestUnpaidOn()).isEqualTo(TODAY.minusDays(40));
                    assertThat(row.daysOwing()).as("counted from the due date").isEqualTo(40);
                });
        assertThat(arrears.owedMinor()).isEqualTo(1_000_000);
        assertThat(reports.arrearsAgeing(school))
                .filteredOn(bucket -> bucket.students() > 0)
                .singleElement()
                .satisfies(bucket -> {
                    assertThat(bucket.label()).isEqualTo("31 to 60 days");
                    assertThat(bucket.owedMinor()).isEqualTo(1_000_000);
                });
    }

    @Test
    void theOverviewSplitsWhatIsOverdueFromWhatFallsDueLater() {
        var owed = reports.owedSummary(school);

        assertThat(owed.studentsOverdue()).isEqualTo(1);
        assertThat(owed.overdueMinor()).isEqualTo(1_000_000);
        assertThat(owed.upcomingMinor()).isEqualTo(4_000_000);
        assertThat(owed.upcomingDueOn()).isEqualTo(TODAY.plusDays(20));
        assertThat(reports.student(school, brian).orElseThrow()).satisfies(row -> {
            assertThat(row.balanceMinor()).isEqualTo(2_000_000);
            assertThat(row.overdueMinor()).isZero();
        });
    }

    @Test
    void aPaymentClearsTheOverdueFeeFirst() {
        pay("MA-2023-0142", 1_200_000);

        assertThat(reports.arrears(school, null, null, 0, 25).items()).isEmpty();
        var owed = reports.owedSummary(school);
        assertThat(owed.overdueMinor()).isZero();
        assertThat(owed.upcomingMinor())
                .as("Achieng's KES 2,000 extra went towards next term")
                .isEqualTo(3_800_000);
        assertThat(reports.student(school, achieng).orElseThrow().overdueMinor())
                .isZero();
    }

    private UUID enrol(String admission, String name) {
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        admission,
                        name,
                        "Grade 7",
                        null,
                        List.of(new StudentDirectory.GuardianDetails("Grace Otieno", "0700000101", "Mother")),
                        List.of()));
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
                        "GRACE OTIENO",
                        null,
                        null,
                        null));
    }
}
