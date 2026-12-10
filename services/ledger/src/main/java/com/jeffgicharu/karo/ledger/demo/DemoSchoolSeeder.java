package com.jeffgicharu.karo.ledger.demo;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.application.StudentRegistration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the demo school on first start when the {@code demo} profile is active. All names and numbers are
 * invented. Runs once: if the school exists it does nothing.
 */
@Component
@Profile("demo")
class DemoSchoolSeeder implements ApplicationRunner {

    static final String SLUG = "mwangaza-academy";

    private static final Logger log = LoggerFactory.getLogger(DemoSchoolSeeder.class);

    private static final List<String[]> STUDENTS = List.of(
            new String[] {"MA-2023-0142", "Achieng Otieno", "Grade 7 East"},
            new String[] {"MA-2023-0157", "Brian Kiprotich", "Grade 7 East"},
            new String[] {"MA-2024-0031", "Faith Wanjiru Mwangi", "Grade 6 West"},
            new String[] {"MA-2024-0032", "Kevin Mwangi", "Grade 4 North"},
            new String[] {"MA-2022-0219", "Halima Abdi", "Grade 8 East"},
            new String[] {"MA-2025-0008", "Joy Chebet", "Grade 1 South"});

    private final Schools schools;
    private final SchoolOnboarding onboarding;
    private final StudentRegistration registration;
    private final TransactionTemplate transactions;
    private final DemoProperties properties;

    DemoSchoolSeeder(
            Schools schools,
            SchoolOnboarding onboarding,
            StudentRegistration registration,
            TransactionTemplate transactions,
            DemoProperties properties) {
        this.schools = schools;
        this.onboarding = onboarding;
        this.registration = registration;
        this.transactions = transactions;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (schools.findIdBySlug(SLUG).isPresent()) {
            return;
        }
        transactions.executeWithoutResult(status -> {
            UUID schoolId = onboarding.createSchool("Mwangaza Academy", SLUG);
            onboarding.addPaybill(schoolId, properties.mpesaShortCode());
            for (String[] student : STUDENTS) {
                registration.register(schoolId, student[0], student[1], student[2]);
            }
        });
        log.info("Created demo school {} with paybill {}", SLUG, properties.mpesaShortCode());
    }
}
