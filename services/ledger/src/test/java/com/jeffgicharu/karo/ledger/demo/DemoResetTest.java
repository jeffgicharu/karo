package com.jeffgicharu.karo.ledger.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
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

    @Test
    void seedsTheDemoSchoolWithInvoicedStudentsOnStartup() {
        UUID school = properties.schoolId();

        assertThat(count("select count(*) from student where school_id = :school", school))
                .isEqualTo(8);
        assertThat(count("select count(*) from invoice where school_id = :school", school))
                .isEqualTo(8);
        assertThat(count("select count(*) from guardian where school_id = :school", school))
                .as("siblings share a guardian")
                .isEqualTo(7);
    }

    @Test
    void rebuildsTheDemoFromNothingEvenThoughItsJournalIsImmutable() {
        UUID school = properties.schoolId();
        long before = count("select count(*) from journal_entry where school_id = :school", school);

        reset.reset(DemoSchoolSeeder.SLUG);
        assertThat(count("select count(*) from school where id = :school", school))
                .isZero();
        assertThat(count("select count(*) from journal_entry where school_id = :school", school))
                .isZero();

        seeder.seed();
        assertThat(count("select count(*) from journal_entry where school_id = :school", school))
                .isEqualTo(before);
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
