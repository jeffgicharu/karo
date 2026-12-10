package com.jeffgicharu.karo.ledger.demo;

import com.jeffgicharu.karo.demo.DemoCalendar.TermDates;
import com.jeffgicharu.karo.demo.DemoCalendar.Terms;
import com.jeffgicharu.karo.demo.DemoFamilies;
import com.jeffgicharu.karo.demo.DemoPupil;
import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.billing.FeeReminders;
import com.jeffgicharu.karo.ledger.config.KaroClock;
import com.jeffgicharu.karo.ledger.review.PaymentSuggestions;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.AcademicTerm;
import com.jeffgicharu.karo.ledger.setup.FeeItem;
import com.jeffgicharu.karo.ledger.setup.PhoneNumber;
import com.jeffgicharu.karo.ledger.setup.SchoolClass;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory.Enrolment;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory.GuardianDetails;
import com.jeffgicharu.karo.security.KaroPrincipal;
import com.jeffgicharu.karo.security.Role;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Builds the demo school's recent past by replaying it through the same commands a school uses, each on the
 * day it happened and by the person who would have done it: Grace Wambui (head teacher) enrols the students
 * and sets the fees, Peter Otieno (bursar) issues invoices and decides what the matching rules could not, and
 * families pay through the payment intake path, mostly by M-Pesa, often in instalments, some late.
 *
 * <p>The last finished term is replayed in full, then the next term from its invoices up to yesterday. Every
 * run is the same (a fixed seed), so the demo looks the same each morning; today's payments come from the
 * traffic simulator. Replayed history is not announced to families (see {@link KaroClock}).
 */
@Component
@Profile("demo")
public class DemoHistory {

    static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    static final KaroPrincipal PETER =
            new KaroPrincipal("9b1d6f3e-2c4a-4e7b-8f10-5a6b7c8d9e01", Role.BURSAR, null, "Peter Otieno", null);
    static final KaroPrincipal GRACE =
            new KaroPrincipal("9b1d6f3e-2c4a-4e7b-8f10-5a6b7c8d9e02", Role.SCHOOL_ADMIN, null, "Grace Wambui", null);

    private static final Logger log = LoggerFactory.getLogger(DemoHistory.class);

    private final Schools schools;
    private final SchoolOnboarding onboarding;
    private final SchoolSetup setup;
    private final StudentDirectory directory;
    private final Billing billing;
    private final PaymentReception reception;
    private final ReviewQueue queue;
    private final PaymentSuggestions suggestions;
    private final FeeReminders reminders;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final DemoProperties properties;

    DemoHistory(
            Schools schools,
            SchoolOnboarding onboarding,
            SchoolSetup setup,
            StudentDirectory directory,
            Billing billing,
            PaymentReception reception,
            ReviewQueue queue,
            PaymentSuggestions suggestions,
            FeeReminders reminders,
            JdbcClient jdbc,
            TransactionTemplate transactions,
            DemoProperties properties) {
        this.schools = schools;
        this.onboarding = onboarding;
        this.setup = setup;
        this.directory = directory;
        this.billing = billing;
        this.reception = reception;
        this.queue = queue;
        this.suggestions = suggestions;
        this.reminders = reminders;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.properties = properties;
    }

    /**
     * The version of the story below. Raise it whenever the replay changes, so that the release carrying the
     * change rebuilds the demo when it starts instead of waiting for the night.
     */
    static final int VERSION = 2;

    /** Whether the demo already holds the history this calendar and this version of the replay call for. */
    boolean isCurrent(UUID school, LocalDate today) {
        String previous = Terms.around(today).previous().name();
        return jdbc.sql("""
                        select exists (select 1 from invoice i join academic_term t on t.id = i.term_id
                                       where i.school_id = :school and t.name = :term)
                           and exists (select 1 from demo_history h where h.school_id = :school and h.version = :version)
                        """)
                .param("school", school)
                .param("term", previous)
                .param("version", VERSION)
                .query(Boolean.class)
                .single();
    }

    void build(LocalDate today) {
        UUID school = properties.schoolId();
        Terms terms = Terms.around(today);
        var plan = new Plan(school, terms, today);
        plan.write();
        plan.steps.sort(Comparator.comparing(Step::at));
        for (Step step : plan.steps) {
            if (!step.at().isBefore(today.atStartOfDay(NAIROBI).toInstant())) {
                continue;
            }
            as(step.actor(), step.at(), step.work());
        }
        jdbc.sql("insert into demo_history (school_id, version, built_at) values (:school, :version, now())")
                .param("school", school)
                .param("version", VERSION)
                .update();
        log.info(
                "Rebuilt the demo school: {} replayed from {} to yesterday ({} steps, {} payments)",
                terms.previous().name(),
                terms.previous().invoicedOn(),
                plan.steps.size(),
                plan.payments);
    }

    private void as(KaroPrincipal actor, Instant at, Runnable work) {
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        if (actor != null) {
            var person =
                    new KaroPrincipal(actor.subject(), actor.role(), properties.schoolId(), actor.displayName(), null);
            context.setAuthentication(new UsernamePasswordAuthenticationToken(person, null, List.of()));
        }
        SecurityContextHolder.setContext(context);
        try {
            KaroClock.at(at, work);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private record Step(Instant at, KaroPrincipal actor, Runnable work) {}

    private enum Habit {
        PAYS_EARLY,
        INSTALMENTS,
        PART_PAYS,
        LATE,
        OVERPAYS
    }

    /** Everything that happened, written as dated steps before any of it runs. */
    private final class Plan {
        final UUID school;
        final Terms terms;
        final LocalDate today;
        final List<Step> steps = new ArrayList<>();
        final Random random = new Random(20_260_831L);
        final List<DemoPupil> pupils = DemoFamilies.pupils();
        final Map<String, UUID> termIds = new HashMap<>();
        final List<String> bursaries = List.of("MA-2025-0008", pupils.get(20).admission());
        int payments;
        int sequence;

        Plan(UUID school, Terms terms, LocalDate today) {
            this.school = school;
            this.terms = terms;
            this.today = today;
        }

        void write() {
            TermDates previous = terms.previous();
            TermDates next = terms.next();
            LocalDate opening = previous.invoicedOn().minusDays(23);
            step(
                    at(opening, 8, 0),
                    null,
                    () -> transactions.executeWithoutResult(status -> {
                        onboarding.createSchool(school, "Mwangaza Academy", DemoSchoolSeeder.SLUG);
                        schools.markDemo(school);
                        onboarding.addPaybill(school, properties.mpesaShortCode());
                        onboarding.addBankAccount(school, DemoSchoolSeeder.DEMO_BANK_ACCOUNT, "Harambee Bank");
                    }));
            // The school's fee items exist before anyone enrols, since enrolment picks the optional ones.
            step(at(opening, 9, 0), GRACE, () -> {
                setup.createFeeItem(school, "TUITION", "Tuition", false);
                setup.createFeeItem(school, "ACTIVITY", "Activity fee", false);
                setup.createFeeItem(school, "LUNCH", "Lunch programme", true);
                setup.createFeeItem(school, "TRANSPORT", "School bus", true);
            });
            LocalDate enrolled = opening.plusDays(1);
            for (int i = 0; i < pupils.size(); i++) {
                DemoPupil pupil = pupils.get(i);
                step(
                        at(enrolled, 9, 0).plusSeconds(40L * i),
                        GRACE,
                        () -> directory.enrolOrUpdate(school, enrolment(pupil)));
            }
            setUpTerm(previous, opening.plusDays(3), 0);
            invoice(previous);
            grantBursaries(previous);
            payTerm(previous);
            stories(previous);
            charges(previous);
            remind(previous);
            setUpTerm(next, next.invoicedOn().minusDays(10), 100_000);
            invoice(next);
            payEarly(next);
        }

        // ---------- Set-up ----------

        void setUpTerm(TermDates term, LocalDate on, long raise) {
            step(at(on, 10, 0), GRACE, () -> {
                AcademicTerm created = setup.createTerm(school, term.name(), term.startsOn(), term.endsOn());
                termIds.put(term.name(), created.id());
                Map<String, FeeItem> items = new HashMap<>();
                for (FeeItem item : setup.feeItems(school)) {
                    items.put(item.code(), item);
                }
                for (SchoolClass schoolClass : setup.classes(school)) {
                    int grade = Integer.parseInt(schoolClass.name().replace("Grade ", ""));
                    long tuition = (grade <= 3 ? 1_650_000 : grade <= 6 ? 1_850_000 : 2_100_000) + raise;
                    setup.setFeeStructure(
                            school,
                            created.id(),
                            schoolClass.id(),
                            Map.of(
                                    items.get("TUITION").id(), tuition,
                                    items.get("ACTIVITY").id(), 150_000L,
                                    items.get("LUNCH").id(), 600_000L,
                                    items.get("TRANSPORT").id(), 900_000L));
                }
            });
        }

        void invoice(TermDates term) {
            step(
                    at(term.invoicedOn(), 8, 30),
                    PETER,
                    () -> billing.issueTermInvoices(school, termIds.get(term.name()), PETER.subject()));
        }

        void grantBursaries(TermDates term) {
            LocalDate on = term.startsOn().plusDays(14);
            for (String admission : bursaries) {
                step(
                        at(on, 11, 15),
                        PETER,
                        () -> billing.grantCredit(
                                school,
                                studentId(admission),
                                termIds.get(term.name()),
                                Billing.CreditKind.BURSARY,
                                "County education bursary",
                                500_000,
                                PETER.subject()));
            }
        }

        /** One-off charges during the term: not every family pays them straight away, so arrears age unevenly. */
        void charges(TermDates term) {
            LocalDate trip = term.startsOn().plusDays(36);
            int n = 0;
            for (DemoPupil pupil : pupils) {
                if (!pupil.className().equals("Grade 7")) {
                    continue;
                }
                step(
                        at(trip, 8, 45).plusSeconds(20L * n),
                        PETER,
                        () -> billing.charge(
                                school,
                                studentId(pupil.admission()),
                                "Science trip to the Kenya Museum",
                                250_000,
                                PETER.subject()));
                if (n++ % 2 == 0) {
                    payAs(
                            pupil,
                            250_000,
                            at(trip.plusDays(3 + n), 18, 10),
                            pupil.admission(),
                            PaymentChannel.MPESA_C2B);
                }
            }
            LocalDate books = term.startsOn().plusDays(64);
            for (String admission :
                    List.of(pupils.get(14).admission(), pupils.get(31).admission())) {
                step(
                        at(books, 11, 30),
                        PETER,
                        () -> billing.charge(
                                school,
                                studentId(admission),
                                "Replacement for a lost library book",
                                120_000,
                                PETER.subject()));
            }
        }

        void remind(TermDates term) {
            step(
                    at(term.startsOn().plusDays(49), 10, 0),
                    PETER,
                    () -> reminders.remind(school, 500_000, PETER.subject()));
        }

        // ---------- What families paid ----------

        /**
         * What a pupil's invoice comes to: the class's tuition, the activity fee and any optional items, less a
         * bursary in the term it was granted.
         */
        long due(DemoPupil pupil, long raise) {
            long tuition = (pupil.grade() <= 3 ? 1_650_000 : pupil.grade() <= 6 ? 1_850_000 : 2_100_000) + raise;
            long total = tuition + 150_000;
            if (pupil.options().contains("LUNCH")) total += 600_000;
            if (pupil.options().contains("TRANSPORT")) total += 900_000;
            if (raise == 0 && bursaries.contains(pupil.admission())) total -= 500_000;
            return total;
        }

        Habit habit(DemoPupil pupil, int index) {
            return switch (pupil.admission()) {
                case "MA-2022-0219" -> Habit.OVERPAYS;
                case "MA-2023-0161", "MA-2024-0031", "MA-2024-0032", "MA-2023-0157" -> Habit.INSTALMENTS;
                case "MA-2023-0142" -> Habit.PART_PAYS;
                default -> {
                    int roll = Math.floorMod(index * 37 + 11, 48);
                    if (roll < 4) yield Habit.LATE;
                    if (roll < 17) yield Habit.PART_PAYS;
                    if (roll < 29) yield Habit.PAYS_EARLY;
                    yield Habit.INSTALMENTS;
                }
            };
        }

        void payTerm(TermDates term) {
            LocalDate from = term.invoicedOn().plusDays(1);
            for (int i = 0; i < pupils.size(); i++) {
                DemoPupil pupil = pupils.get(i);
                if (story(pupil)) {
                    continue;
                }
                long owed = due(pupil, 0);
                switch (habit(pupil, i)) {
                    case PAYS_EARLY -> pay(pupil, owed, day(from, 0, 10));
                    case INSTALMENTS -> {
                        long first = round(owed * (40 + random.nextInt(20)) / 100);
                        long second = round((owed - first) / 2);
                        pay(pupil, first, day(from, 0, 14));
                        pay(pupil, second, day(term.startsOn(), 20, 40));
                        if (owed - first - second > 0) {
                            pay(pupil, owed - first - second, day(term.startsOn(), 45, 70));
                        }
                    }
                    case PART_PAYS -> {
                        long first = round(owed * (25 + random.nextInt(20)) / 100);
                        pay(pupil, first, day(from, 2, 20));
                        if (random.nextBoolean()) {
                            pay(pupil, round(owed * (15 + random.nextInt(20)) / 100), day(term.startsOn(), 30, 60));
                        }
                    }
                    case LATE -> {
                        pay(pupil, round(owed * (50 + random.nextInt(30)) / 100), day(term.endsOn(), 6, 20));
                    }
                    case OVERPAYS -> pay(pupil, owed + 200_000, day(from, 1, 8));
                }
            }
        }

        boolean story(DemoPupil pupil) {
            return List.of("MA-2023-0157", "MA-2024-0031", "MA-2024-0032", "MA-2023-0161")
                    .contains(pupil.admission());
        }

        /** The stories that show the review queue at work. */
        void stories(TermDates term) {
            DemoPupil brian = pupil("MA-2023-0157");
            DemoPupil faith = pupil("MA-2024-0031");
            DemoPupil kevin = pupil("MA-2024-0032");
            DemoPupil wycliffe = pupil("MA-2023-0161");

            // A mistyped admission number, matched by hand the next morning.
            pay(brian, round(due(brian, 0) / 2), at(term.invoicedOn().plusDays(4), 7, 40));
            UUID mistyped = payAs(
                    brian, 400_000, at(term.startsOn().plusDays(11), 19, 12), "MA-2023-0175", PaymentChannel.MPESA_C2B);
            decide(
                    at(nextWorkingDay(term.startsOn().plusDays(11)), 9, 10),
                    mistyped,
                    brian,
                    "Mary Kiprotich typed MA-2023-0175; Brian's admission number is MA-2023-0157");
            pay(
                    brian,
                    due(brian, 0) - round(due(brian, 0) / 2) - 400_000,
                    at(term.startsOn().plusDays(52), 13, 3));

            // James pays for both children; one payment went to the wrong child and was put right.
            pay(faith, round(due(faith, 0) / 2), at(term.invoicedOn().plusDays(2), 18, 30));
            pay(kevin, round(due(kevin, 0) / 2), at(term.invoicedOn().plusDays(2), 18, 36));
            LocalDate mixedUp = term.startsOn().plusDays(33);
            UUID mwangi = payAs(faith, 1_000_000, at(mixedUp, 20, 5), "mwangi", PaymentChannel.MPESA_C2B);
            UUID wrong =
                    decide(at(nextWorkingDay(mixedUp), 9, 20), mwangi, kevin, "James Mwangi's payment, for his son");
            LocalDate corrected = nextWorkingDay(nextWorkingDay(mixedUp));
            step(at(corrected, 10, 5), PETER, () -> {
                if (decisions.containsKey(wrong)) {
                    queue.reverseAllocation(
                            school,
                            allocationOf(wrong),
                            "James called: this was for Faith, not Kevin",
                            PETER.subject());
                }
            });
            decide(at(corrected, 10, 7), mwangi, faith, "James Mwangi confirmed by phone: for Faith");
            pay(
                    kevin,
                    due(kevin, 0) - round(due(kevin, 0) / 2),
                    at(term.startsOn().plusDays(40), 7, 55));

            // Rose pays twice by mistake; the duplicate is dismissed, refunded and the refund recorded.
            LocalDate twice = term.startsOn().plusDays(8);
            UUID first = payAs(wycliffe, 1_000_000, at(twice, 10, 2), wycliffe.admission(), PaymentChannel.MPESA_C2B);
            UUID duplicate = payAs(wycliffe, 1_000_000, at(twice, 10, 5), "fees", PaymentChannel.MPESA_C2B);
            step(at(nextWorkingDay(twice), 9, 30), PETER, () -> {
                if (!waiting(duplicate)) {
                    return;
                }
                suggestions.active(school, duplicate).stream()
                        .findFirst()
                        .ifPresent(s -> queue.dismissSuggestion(
                                school,
                                duplicate,
                                s.id(),
                                "Duplicate of " + codes.get(first) + ": Rose Ouma paid the same KES 10,000 three"
                                        + " minutes earlier, and that payment is already on Wycliffe's account",
                                PETER.subject()));
                queue.requestRefund(
                        school, duplicate, "Refund Rose Ouma's duplicate payment by M-Pesa reversal", PETER.subject());
            });
            LocalDate roseRefunded = nextWorkingDay(nextWorkingDay(twice));
            step(at(roseRefunded, 14, 20), PETER, () -> {
                if (flaggedForRefund(duplicate)) {
                    queue.recordRefund(school, duplicate, "T" + code(100_001), roseRefunded, null, PETER.subject());
                }
            });
            pay(wycliffe, due(wycliffe, 0) - 1_000_000, at(term.startsOn().plusDays(44), 12, 30));

            // Someone who is not a parent pays the school's paybill by mistake.
            LocalDate stranger = term.startsOn().plusDays(44);
            UUID unknown = receive(
                    at(stranger, 15, 41),
                    PaymentChannel.MPESA_C2B,
                    properties.mpesaShortCode(),
                    "school fees",
                    500_000,
                    "PETER KAMAU",
                    "254722000999",
                    null);
            step(at(stranger.plusDays(2), 11, 0), PETER, () -> {
                if (waiting(unknown)) {
                    queue.requestRefund(
                            school,
                            unknown,
                            "Not a family at the school: Peter Kamau paid our paybill by mistake. Refund agreed by phone",
                            PETER.subject());
                }
            });
            LocalDate kamauRefunded = nextWorkingDay(stranger.plusDays(2));
            step(at(kamauRefunded, 10, 15), PETER, () -> {
                if (flaggedForRefund(unknown)) {
                    queue.recordRefund(
                            school,
                            unknown,
                            "T" + code(100_002),
                            kamauRefunded,
                            "Peter Kamau confirmed by phone that the money arrived",
                            PETER.subject());
                }
            });
        }

        /** Next term: early payers from the invoice date to yesterday, and a few payments still waiting. */
        void payEarly(TermDates term) {
            LocalDate from = term.invoicedOn().plusDays(1);
            LocalDate last = today.minusDays(1);
            if (last.isBefore(from)) {
                return;
            }
            long span = Math.max(1, last.toEpochDay() - from.toEpochDay());
            for (int i = 0; i < pupils.size(); i++) {
                DemoPupil pupil = pupils.get(i);
                if (Math.floorMod(i * 29 + 5, 10) < 4) {
                    long owed = due(pupil, 100_000);
                    long amount = random.nextInt(3) == 0 ? owed : round(owed * (30 + random.nextInt(40)) / 100);
                    pay(
                            pupil,
                            amount,
                            at(from.plusDays(random.nextLong(span + 1)), 7 + random.nextInt(12), random.nextInt(60)));
                }
            }
            // Recent payments the rules could not place, left for Peter.
            LocalDate recent = last.isBefore(from) ? from : last;
            payAs(pupil("MA-2024-0047"), 800_000, at(recent, 12, 14), "natasha term 1", PaymentChannel.MPESA_C2B);
            receive(
                    at(recent, 16, 2),
                    PaymentChannel.MPESA_C2B,
                    properties.mpesaShortCode(),
                    "fees grade 4",
                    1_200_000,
                    "SAMUEL OTIENO",
                    "254733812045",
                    null);
            payAs(pupil("MA-2025-0008"), 650_000, at(recent.minusDays(1), 18, 47), "joy", PaymentChannel.MPESA_C2B);
        }

        // ---------- Payments ----------

        void pay(DemoPupil pupil, long amount, Instant when) {
            double roll = random.nextDouble();
            if (roll < 0.74) {
                payAs(pupil, amount, when, pupil.admission(), PaymentChannel.MPESA_C2B);
            } else if (roll < 0.84) {
                String spaced = pupil.admission()
                        .toLowerCase(Locale.ROOT)
                        .replaceFirst("-", "")
                        .replace("-", " ");
                payAs(pupil, amount, when, spaced, PaymentChannel.MPESA_C2B);
            } else if (roll < 0.92) {
                UUID id = payAs(
                        pupil,
                        amount,
                        when,
                        pupil.firstName().toLowerCase(Locale.ROOT) + " fees",
                        PaymentChannel.MPESA_C2B);
                decide(
                        at(nextWorkingDay(LocalDate.ofInstant(when, NAIROBI)), 9, 0)
                                .plusSeconds(60L * (sequence % 50)),
                        id,
                        pupil,
                        "Reference \"" + pupil.firstName().toLowerCase(Locale.ROOT) + " fees\" from " + pupil.guardian()
                                + "'s phone");
            } else {
                // A deposit at the branch, collected from the statement feed: the depositor's name and what the
                // cashier wrote. Most are placed by the rules; Peter places the rest the next working morning.
                LocalDate banked = LocalDate.ofInstant(when, NAIROBI);
                UUID id = receive(
                        banked.atTime(12, 0).atZone(NAIROBI).toInstant(),
                        PaymentChannel.BANK_FEED,
                        DemoSchoolSeeder.DEMO_BANK_ACCOUNT,
                        null,
                        amount,
                        pupil.guardian().toUpperCase(Locale.ROOT),
                        null,
                        random.nextBoolean()
                                ? "CASH DEP " + pupil.name().toUpperCase(Locale.ROOT) + " "
                                        + pupil.className().toUpperCase(Locale.ROOT)
                                : "CHQ DEP FEES " + pupil.admission());
                decide(
                        at(nextWorkingDay(banked), 9, 30).plusSeconds(60L * (sequence % 50)),
                        id,
                        pupil,
                        "Bank deposit by " + pupil.guardian() + " for " + pupil.firstName());
            }
        }

        UUID payAs(DemoPupil pupil, long amount, Instant when, String reference, PaymentChannel channel) {
            return receive(
                    when,
                    channel,
                    properties.mpesaShortCode(),
                    reference,
                    amount,
                    pupil.guardian().toUpperCase(Locale.ROOT),
                    PhoneNumber.parse(pupil.phone()).value(),
                    null);
        }

        UUID receive(
                Instant when,
                PaymentChannel channel,
                String account,
                String reference,
                long amount,
                String payer,
                String phone,
                String narrative) {
            int n = sequence++;
            UUID paymentId = UUID.nameUUIDFromBytes(("demo-payment-" + n).getBytes(StandardCharsets.UTF_8));
            String code = (channel == PaymentChannel.MPESA_C2B ? "T" : "HB") + code(n);
            codes.put(paymentId, code);
            String hash = phone == null ? null : PhoneNumber.parse(phone).sha256();
            var event = new PaymentReceived(
                    paymentId, channel, account, code, reference, amount, "KES", when, payer, phone, hash, narrative);
            // A fresh event ID on every run: the record of handled events outlives the nightly reset, and a
            // replayed payment must not be mistaken for one already handled. The payment itself is still
            // unique by its reference, which the reset clears.
            UUID eventId = UUID.randomUUID();
            // Notifications reach Karo a few seconds after the money moves.
            step(when.plusSeconds(4), null, () -> reception.receive(eventId, event));
            payments++;
            return paymentId;
        }

        /** Peter places a payment the rules left in the queue; nothing happens if they placed it after all. */
        UUID decide(Instant when, UUID paymentId, DemoPupil pupil, String reason) {
            UUID allocation = UUID.nameUUIDFromBytes(("demo-decision-" + paymentId).getBytes(StandardCharsets.UTF_8));
            step(when, PETER, () -> {
                long left = jdbc.sql("select unallocated_minor from payment where id = :id and status = 'UNMATCHED'")
                        .param("id", paymentId)
                        .query(Long.class)
                        .optional()
                        .orElse(0L);
                if (left == 0) {
                    return;
                }
                UUID student = studentId(pupil.admission());
                UUID suggestion = suggestions.active(school, paymentId).stream()
                        .filter(s -> s.shares().size() == 1
                                && s.shares().getFirst().studentId().equals(student))
                        .map(PaymentSuggestions.StoredSuggestion::id)
                        .findFirst()
                        .orElse(null);
                queue.allocate(
                        school,
                        paymentId,
                        List.of(new ReviewQueue.Share(student, left)),
                        reason,
                        suggestion,
                        PETER.subject());
                decisions.put(allocation, paymentId);
            });
            return allocation;
        }

        final Map<UUID, UUID> decisions = new LinkedHashMap<>();

        /** Each replayed payment's provider reference, so a later step can name it. */
        final Map<UUID, String> codes = new HashMap<>();

        boolean flaggedForRefund(UUID paymentId) {
            return jdbc.sql("select exists (select 1 from payment where id = :id and status = 'REFUND_REQUESTED')")
                    .param("id", paymentId)
                    .query(Boolean.class)
                    .single();
        }

        boolean waiting(UUID paymentId) {
            return jdbc.sql("select exists (select 1 from payment where id = :id and status = 'UNMATCHED')")
                    .param("id", paymentId)
                    .query(Boolean.class)
                    .single();
        }

        UUID allocationOf(UUID decision) {
            UUID payment = decisions.get(decision);
            return jdbc.sql("""
                            select id from payment_allocation where payment_id = :payment and reversed_at is null
                            order by decided_at desc limit 1
                            """).param("payment", payment).query(UUID.class).single();
        }

        // ---------- Helpers ----------

        void step(Instant when, KaroPrincipal actor, Runnable work) {
            steps.add(new Step(when, actor, work));
        }

        Instant day(LocalDate start, int fromDays, int toDays) {
            LocalDate date = start.plusDays(fromDays + random.nextInt(Math.max(1, toDays - fromDays)));
            return at(date, 6 + random.nextInt(15), random.nextInt(60));
        }

        Instant at(LocalDate date, int hour, int minute) {
            return date.atTime(LocalTime.of(hour, minute)).atZone(NAIROBI).toInstant();
        }

        long round(long minor) {
            return Math.max(50_000, Math.round(minor / 50_000.0) * 50_000);
        }

        UUID studentId(String admission) {
            return jdbc.sql("select id from student where school_id = :school and admission_number = :admission")
                    .param("school", school)
                    .param("admission", admission)
                    .query(UUID.class)
                    .single();
        }

        DemoPupil pupil(String admission) {
            return pupils.stream()
                    .filter(p -> p.admission().equals(admission))
                    .findFirst()
                    .orElseThrow();
        }

        String code(int n) {
            String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            var r = new Random(n * 7919L + 17);
            var out = new StringBuilder();
            for (int i = 0; i < 9; i++) {
                out.append(alphabet.charAt(r.nextInt(alphabet.length())));
            }
            return out.toString();
        }

        Enrolment enrolment(DemoPupil pupil) {
            return new Enrolment(
                    pupil.admission(),
                    pupil.name(),
                    pupil.className(),
                    pupil.stream(),
                    List.of(new GuardianDetails(
                            pupil.guardian(), pupil.phone(), pupil.relationship(), pupil.language())),
                    pupil.options());
        }
    }

    static LocalDate nextWorkingDay(LocalDate date) {
        LocalDate next = date.plusDays(1);
        while (next.getDayOfWeek() == DayOfWeek.SUNDAY || next.getDayOfWeek() == DayOfWeek.SATURDAY) {
            next = next.plusDays(1);
        }
        return next;
    }
}
