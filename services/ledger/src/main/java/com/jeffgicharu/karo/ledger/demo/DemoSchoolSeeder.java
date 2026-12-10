package com.jeffgicharu.karo.ledger.demo;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import com.jeffgicharu.karo.ledger.setup.AcademicTerm;
import com.jeffgicharu.karo.ledger.setup.FeeItem;
import com.jeffgicharu.karo.ledger.setup.SchoolClass;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory.Enrolment;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory.GuardianDetails;
import com.jeffgicharu.karo.security.KaroPrincipal;
import com.jeffgicharu.karo.security.Role;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the demo school on first start when the {@code demo} profile is active: classes, a term, fee items
 * and structures, students with guardians, and the term's invoices. Every name and phone number is invented,
 * and SMS from the demo only ever reach the messaging provider's sandbox.
 */
@Component
@Profile("demo")
class DemoSchoolSeeder implements ApplicationRunner {

    static final String SLUG = "mwangaza-academy";

    /** At the simulated legacy bank; see simulators/bank. */
    static final String DEMO_BANK_ACCOUNT = "0120445566";

    private static final Logger log = LoggerFactory.getLogger(DemoSchoolSeeder.class);
    static final String DEMO_ACTOR = "system:demo";

    private final Schools schools;
    private final SchoolOnboarding onboarding;
    private final SchoolSetup setup;
    private final StudentDirectory directory;
    private final Billing billing;
    private final TransactionTemplate transactions;
    private final DemoProperties properties;
    private final DemoReset reset;
    private final JdbcClient jdbc;

    DemoSchoolSeeder(
            Schools schools,
            SchoolOnboarding onboarding,
            SchoolSetup setup,
            StudentDirectory directory,
            Billing billing,
            TransactionTemplate transactions,
            DemoProperties properties,
            DemoReset reset,
            JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.schools = schools;
        this.onboarding = onboarding;
        this.setup = setup;
        this.directory = directory;
        this.billing = billing;
        this.transactions = transactions;
        this.properties = properties;
        this.reset = reset;
    }

    @Override
    public void run(ApplicationArguments args) {
        var existing = schools.findIdBySlug(SLUG);
        if (existing.isPresent()
                && existing.get().equals(properties.schoolId())
                && hasTerm(existing.get())
                && collectsInto(properties.mpesaShortCode())
                && hasAuditHistory(existing.get())) {
            return;
        }
        // A demo school from an older seed (different ID or paybill, no fee set-up, or seeded before the audit
        // log existed) is rebuilt from scratch.
        reset.reset(SLUG);
        seed();
    }

    /**
     * Builds the demo school from nothing, through the same audited commands a school uses, so the audit log
     * shows its history from the first visit. The work is attributed to "Demo set-up".
     */
    void seed() {
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                new KaroPrincipal(DEMO_ACTOR, Role.SCHOOL_ADMIN, properties.schoolId(), "Demo set-up", null),
                null,
                List.of()));
        SecurityContextHolder.setContext(context);
        try {
            seedAll();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private void seedAll() {
        UUID school = properties.schoolId();
        AcademicTerm term = transactions.execute(status -> seedSchool(school));
        var run = billing.issueTermInvoices(school, term.id(), DEMO_ACTOR);
        log.info(
                "Created demo school {} with paybill {} and {} invoices",
                SLUG,
                properties.mpesaShortCode(),
                run.issued());
    }

    private boolean hasAuditHistory(UUID school) {
        return jdbc.sql("select exists (select 1 from audit_event where school_id = :school)")
                .param("school", school)
                .query(Boolean.class)
                .single();
    }

    private boolean hasTerm(UUID school) {
        return !setup.terms(school).isEmpty();
    }

    private boolean collectsInto(String paybill) {
        return schools.findCollectionAccount(CollectionChannel.MPESA_PAYBILL, paybill)
                .map(account -> account.schoolId().equals(properties.schoolId()))
                .orElse(false);
    }

    private AcademicTerm seedSchool(UUID school) {
        onboarding.createSchool(school, "Mwangaza Academy", SLUG);
        schools.markDemo(school);
        onboarding.addPaybill(school, properties.mpesaShortCode());
        onboarding.addBankAccount(school, DEMO_BANK_ACCOUNT, "Harambee Bank");
        AcademicTerm term = setup.createTerm(school, "Term 1 2027", LocalDate.of(2027, 1, 5), LocalDate.of(2027, 4, 2));
        FeeItem tuition = setup.createFeeItem(school, "TUITION", "Tuition", false);
        FeeItem activity = setup.createFeeItem(school, "ACTIVITY", "Activity fee", false);
        FeeItem lunch = setup.createFeeItem(school, "LUNCH", "Lunch programme", true);
        FeeItem transport = setup.createFeeItem(school, "TRANSPORT", "School bus", true);

        for (String[] student : STUDENTS) {
            directory.enrolOrUpdate(
                    school,
                    new Enrolment(
                            student[0],
                            student[1],
                            student[2],
                            student[3],
                            List.of(new GuardianDetails(
                                    student[4], student[5], student[6], KISWAHILI.contains(student[5]) ? "sw" : "en")),
                            student[7].isEmpty() ? List.of() : List.of(student[7].split(";"))));
        }
        for (SchoolClass schoolClass : setup.classes(school)) {
            long tuitionFee = schoolClass.name().equals("Grade 8") ? 2_100_000 : 1_850_000;
            setup.setFeeStructure(
                    school,
                    term.id(),
                    schoolClass.id(),
                    Map.of(
                            tuition.id(), tuitionFee,
                            activity.id(), 150_000L,
                            lunch.id(), 600_000L,
                            transport.id(), 900_000L));
        }
        return term;
    }

    /** Guardians who get their messages in Kiswahili, so the demo shows both languages. */
    private static final java.util.Set<String> KISWAHILI = java.util.Set.of("0700000104", "0700000106");

    /** Admission number, name, class, stream, guardian, guardian phone, relationship, optional items. */
    private static final List<String[]> STUDENTS = List.of(
            new String[] {
                "MA-2023-0142", "Achieng Otieno", "Grade 7", "East", "Grace Otieno", "0700000101", "Mother", "LUNCH"
            },
            new String[] {
                "MA-2023-0157", "Brian Kiprotich", "Grade 7", "East", "Mary Kiprotich", "0700000102", "Mother", ""
            },
            new String[] {
                "MA-2024-0031",
                "Faith Wanjiru Mwangi",
                "Grade 6",
                "West",
                "James Mwangi",
                "0700000103",
                "Father",
                "TRANSPORT"
            },
            new String[] {
                "MA-2024-0032", "Kevin Mwangi", "Grade 4", "North", "James Mwangi", "0700000103", "Father", "TRANSPORT"
            },
            new String[] {
                "MA-2022-0219", "Halima Abdi", "Grade 8", "East", "Amina Abdi", "0700000104", "Mother", "LUNCH"
            },
            new String[] {
                "MA-2025-0008",
                "Joy Chebet",
                "Grade 1",
                "South",
                "Daniel Chebet",
                "0700000105",
                "Father",
                "TRANSPORT;LUNCH"
            },
            new String[] {"MA-2023-0161", "Wycliffe Ouma", "Grade 7", "East", "Rose Ouma", "0700000106", "Mother", ""},
            new String[] {
                "MA-2024-0047", "Natasha Njeri", "Grade 6", "West", "Peter Njoroge", "0700000107", "Father", "LUNCH"
            });
}
