package com.jeffgicharu.karo.simulators.bank.traffic;

import com.jeffgicharu.karo.demo.DemoPupil;
import com.jeffgicharu.karo.simulators.bank.TransactionStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * The demo's day. While the day is open, families who still owe pay by M-Pesa at random moments, about as often
 * as a school of this size sees (see {@link DayPlan}); now and then Safaricom re-sends a confirmation; and during
 * branch hours, the odd deposit is made at the bank. Nothing here calls Safaricom: payments go straight to
 * intake's callback, the way Safaricom would send them.
 */
public class Traffic implements SmartLifecycle {

    static final String DEMO_ACCOUNT = "0120445566";
    static final int TICK_SECONDS = 30;
    private static final Logger log = LoggerFactory.getLogger(Traffic.class);

    private final TrafficProperties properties;
    private final IntakeCallbacks intake;
    private final LedgerBalances balances;
    private final TransactionStore bank;
    private final PaymentMaker payments;
    private final DayPlan plan;
    private final RandomGenerator random;
    private final Clock clock;
    private final MeterRegistry meters;
    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    Traffic(
            TrafficProperties properties,
            IntakeCallbacks intake,
            LedgerBalances balances,
            TransactionStore bank,
            PaymentMaker payments,
            RandomGenerator random,
            Clock clock,
            MeterRegistry meters) {
        this.properties = properties;
        this.intake = intake;
        this.balances = balances;
        this.bank = bank;
        this.payments = payments;
        this.plan = new DayPlan(properties.paymentsPerDay());
        this.random = random;
        this.clock = clock;
        this.meters = meters;
    }

    /** One tick of the day. Public so tests can drive it. */
    public void tick() {
        LocalTime now = LocalTime.now(clock.withZone(properties.zone()));
        if (now.isBefore(properties.opensAt()) || !now.isBefore(properties.closesAt())) {
            return;
        }
        LocalDate today = LocalDate.now(clock.withZone(properties.zone()));
        double ticksPerHour = 3600.0 / TICK_SECONDS;
        double perTick = plan.expected(today)
                * DayPlan.hourWeight(now)
                / (DayPlan.weightOfDay(properties.opensAt(), properties.closesAt()) * ticksPerHour);
        if (random.nextDouble() < perTick) {
            pay();
        }
        boolean branchOpen = !now.isBefore(LocalTime.of(9, 0))
                && now.isBefore(LocalTime.of(16, 0))
                && today.getDayOfWeek() != java.time.DayOfWeek.SUNDAY;
        if (branchOpen && random.nextDouble() < properties.depositsPerWeek() / (6 * 7 * ticksPerHour)) {
            deposit();
        }
    }

    void pay() {
        C2bNotification payment;
        String admission = null;
        long amount = 0;
        if (payments.stranger()) {
            payment = payments.fromStranger();
        } else {
            Map<String, Long> owed = balances.current();
            var pupil = payments.pick(owed);
            if (pupil.isEmpty()) {
                return;
            }
            admission = pupil.get().admission();
            amount = payments.amount(owed.get(admission));
            payment = payments.forFamily(pupil.get(), amount);
        }
        try {
            intake.send(payment);
            if (admission != null) {
                balances.paid(admission, amount);
            }
            meters.counter("harambee.traffic.payments").increment();
            if (scheduler != null && random.nextInt(100) < 5) {
                scheduler.schedule(() -> resend(payment), 30 + random.nextInt(60), TimeUnit.SECONDS);
            }
        } catch (RuntimeException e) {
            log.warn("Intake did not take payment {}: {}", payment.transId(), e.getMessage());
        }
    }

    private void resend(C2bNotification payment) {
        try {
            intake.resend(payment);
            meters.counter("harambee.traffic.resent").increment();
        } catch (RuntimeException e) {
            log.warn("Intake did not take the resent payment {}: {}", payment.transId(), e.getMessage());
        }
    }

    void deposit() {
        Map<String, Long> owed = balances.current();
        var picked = payments.pick(owed);
        if (picked.isEmpty()) {
            return;
        }
        DemoPupil pupil = picked.get();
        long amount = payments.amount(owed.get(pupil.admission()));
        // As cashiers write them: the child's name and class, a short admission number, or the full one.
        String narrative = switch (random.nextInt(3)) {
            case 0 ->
                "CASH DEP " + pupil.name().toUpperCase(Locale.ROOT) + " "
                        + pupil.className().toUpperCase(Locale.ROOT);
            case 1 ->
                "AGENCY DEP " + pupil.firstName().toUpperCase(Locale.ROOT) + " ADM "
                        + pupil.admission().substring(pupil.admission().lastIndexOf('-') + 1);
            default -> "CHQ DEP FEES " + pupil.admission();
        };
        bank.deposit(DEMO_ACCOUNT, amount, narrative, null, pupil.guardian().toUpperCase(Locale.ROOT), null);
        balances.paid(pupil.admission(), amount);
        meters.counter("harambee.traffic.deposits").increment();
    }

    @Override
    public void start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("traffic").daemon().factory());
        scheduler.scheduleWithFixedDelay(
                () -> {
                    try {
                        tick();
                    } catch (RuntimeException e) {
                        log.warn("Traffic tick failed", e);
                    }
                },
                TICK_SECONDS,
                TICK_SECONDS,
                TimeUnit.SECONDS);
        running = true;
        log.info(
                "Demo traffic on: about {} M-Pesa payments on an ordinary day, from {} to {}",
                properties.paymentsPerDay(),
                properties.opensAt(),
                properties.closesAt());
    }

    @Override
    public void stop() {
        running = false;
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
