package com.jeffgicharu.karo.ledger.demo;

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
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@ActiveProfiles("demo")
@Import({KaroContainers.class, TestTokens.Trust.class})
class DemoResetTest {

    @Autowired
    DemoSchoolSeeder seeder;

    @Autowired
    org.springframework.web.context.WebApplicationContext context;

    @Autowired
    DemoReset reset;

    @Autowired
    DemoProperties properties;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Billing billing;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    PaymentReception reception;

    @Autowired
    ReviewQueue queue;

    @Autowired
    FeeReminders reminders;

    @Test
    void seedsTheDemoSchoolWithInvoicedStudentsOnStartup() {
        UUID school = properties.schoolId();

        assertThat(count("select count(*) from student where school_id = :school", school))
                .isEqualTo(48);
        assertThat(jdbc.sql("select version from demo_history where school_id = :school")
                        .param("school", school)
                        .query(Integer.class)
                        .single())
                .as("the build records the replay's version, so a changed replay rebuilds the demo on release")
                .isEqualTo(DemoHistory.VERSION);
        assertThat(count("select count(*) from guardian where school_id = :school", school))
                .as("seven families have two children here")
                .isEqualTo(41);
        assertThat(count("select count(*) from invoice where school_id = :school", school))
                .as("the last finished term, and the next once it is invoiced")
                .isGreaterThanOrEqualTo(48);
        assertThat(count("select count(*) from payment where school_id = :school", school))
                .isGreaterThan(80);
        assertThat(jdbc.sql("select distinct actor_name from audit_event where school_id = :school")
                        .param("school", school)
                        .query(String.class)
                        .list())
                .as("the history shows who did what")
                .contains("Grace Wambui", "Peter Otieno", "Automatic matching");
        assertThat(count(
                        "select count(*) from audit_event where school_id = :school and occurred_at < now() - interval '30 days'",
                        school))
                .as("history is dated when it happened")
                .isPositive();
        assertThat(count("select count(*) from payment where school_id = :school and status = 'REFUNDED'", school))
                .as("the duplicate and the stranger's payment, refunded and recorded")
                .isEqualTo(2);
        assertThat(count(
                        "select count(*) from payment_allocation where school_id = :school and reversed_at is not null",
                        school))
                .as("the payment put on the wrong child and corrected")
                .isEqualTo(1);
    }

    @Test
    void hasNoSimulatorFeedUnlessTheDeploymentSwitchesItOn() throws Exception {
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context)
                .build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/internal/demo/balances"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isNotFound());
    }

    @Test
    void rebuildsTheDemoFromNothingEvenThoughItsJournalIsImmutable() {
        UUID school = properties.schoolId();
        long before = count("select count(*) from journal_entry where school_id = :school", school);
        useTheDemo(school);

        reset.reset(DemoSchoolSeeder.SLUG);
        assertThat(count("select count(*) from school where id = :school", school))
                .isZero();
        assertThat(count("select count(*) from journal_entry where school_id = :school", school))
                .isZero();

        seeder.seed();
        assertThat(count("select count(*) from journal_entry where school_id = :school", school))
                .isEqualTo(before);
    }

    /** A day of demo use: payments applied and queued, suggestions, a decision, an AI call and reminders. */
    private void useTheDemo(UUID school) {
        String paybill = jdbc.sql(
                        "select account_number from collection_account where school_id = :s and channel = 'MPESA_PAYBILL'")
                .param("s", school)
                .query(String.class)
                .single();
        for (String reference : List.of("MA-2023-0142", "mwangi kids", "FEES")) {
            reception.receive(
                    UUID.randomUUID(),
                    new PaymentReceived(
                            UUID.randomUUID(),
                            PaymentChannel.MPESA_C2B,
                            paybill,
                            "Q" + UUID.randomUUID().toString().substring(0, 9).toUpperCase(),
                            reference,
                            500_000,
                            "KES",
                            Instant.now(),
                            "JAMES MWANGI",
                            "254700000103",
                            null,
                            null));
        }
        UUID queued = jdbc.sql("select id from payment where school_id = :s and status = 'UNMATCHED' limit 1")
                .param("s", school)
                .query(UUID.class)
                .single();
        queue.requestRefund(school, queued, "Parent asked for it back", "staff:test");
        jdbc.sql("""
                        insert into ai_call (id, school_id, payment_id, fingerprint, outcome, cost_usd)
                        values (gen_random_uuid(), :s, :p, 'x', 'NO_MATCH', 0)
                        """).param("s", school).param("p", queued).update();
        reminders.remind(school, 100_000, "staff:test");
        assertThat(count("select count(*) from payment_suggestion where school_id = :school", school))
                .isPositive();
    }

    @Test
    void neverDeletesARealSchoolsJournalEvenWhenTheResetSwitchIsOn() {
        UUID real = onboarding.createSchool("Real School", "real-" + UUID.randomUUID());
        directory.enrolOrUpdate(
                real, new StudentDirectory.Enrolment("R-1", "Real Pupil", null, null, List.of(), List.of()));
        UUID pupil = directory
                .search(real, null, "R-1", PageRequest.of(0, 1))
                .getContent()
                .getFirst()
                .id();
        billing.charge(real, pupil, "Uniform", 250_000, "test");

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
                    jdbc.sql("set local karo.demo_reset = 'on'").update();
                    jdbc.sql(
                                    "delete from journal_line where entry_id in (select id from journal_entry where school_id = :school)")
                            .param("school", real)
                            .update();
                }))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("immutable");
    }

    private long count(String sql, UUID school) {
        return jdbc.sql(sql).param("school", school).query(Long.class).single();
    }
}
