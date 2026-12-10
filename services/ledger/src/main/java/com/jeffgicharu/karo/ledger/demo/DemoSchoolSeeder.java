package com.jeffgicharu.karo.ledger.demo;

import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the public demo school ready when the {@code demo} profile is active. On start, a missing or outdated
 * demo (another ID or paybill, or without the history today's calendar calls for) is rebuilt; every night at
 * 03:00 Nairobi time it is rebuilt from scratch, so each day's visitors find it as described. Every name and
 * phone number is invented, and SMS from the demo only ever reach the messaging provider's sandbox.
 */
@Component
@Profile("demo")
class DemoSchoolSeeder implements ApplicationRunner {

    static final String SLUG = "mwangaza-academy";

    /** The demo school's account at Harambee Bank, the simulated bank behind the SOAP statement feed. */
    static final String DEMO_BANK_ACCOUNT = "0120445566";

    private static final Logger log = LoggerFactory.getLogger(DemoSchoolSeeder.class);

    private final Schools schools;
    private final DemoProperties properties;
    private final DemoReset reset;
    private final DemoHistory history;
    private final Clock clock;

    DemoSchoolSeeder(Schools schools, DemoProperties properties, DemoReset reset, DemoHistory history, Clock clock) {
        this.schools = schools;
        this.properties = properties;
        this.reset = reset;
        this.history = history;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        var existing = schools.findIdBySlug(SLUG);
        if (existing.isPresent()
                && existing.get().equals(properties.schoolId())
                && collectsInto(properties.mpesaShortCode())
                && history.isCurrent(existing.get(), today())) {
            return;
        }
        rebuild();
    }

    /** Every night, before anyone is up: yesterday's visitors' changes go, and the history moves on a day. */
    @Scheduled(cron = "0 0 3 * * *", zone = "Africa/Nairobi")
    void nightly() {
        log.info("Rebuilding the demo school for the new day");
        rebuild();
    }

    void rebuild() {
        reset.reset(SLUG);
        seed();
    }

    /** Builds the demo school from nothing, by replaying its history. */
    void seed() {
        history.build(today());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(DemoHistory.NAIROBI));
    }

    private boolean collectsInto(String paybill) {
        return schools.findCollectionAccount(CollectionChannel.MPESA_PAYBILL, paybill)
                .map(account -> account.schoolId().equals(properties.schoolId()))
                .orElse(false);
    }
}
