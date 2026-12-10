package com.jeffgicharu.karo.simulators.bank.traffic;

import com.jeffgicharu.karo.demo.DemoFamilies;
import com.jeffgicharu.karo.demo.DemoPupil;
import com.jeffgicharu.karo.simulators.bank.TransactionStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * The demo's day: while the day is open, families pay by M-Pesa at random moments (a few each hour), now and
 * then Safaricom re-sends a confirmation, and a few deposits are made at the bank during branch hours. Nothing
 * here calls Safaricom: payments go straight to intake's callback, the way Safaricom would send them.
 */
public class Traffic implements SmartLifecycle {

    static final String DEMO_ACCOUNT = "0120445566";
    private static final Logger log = LoggerFactory.getLogger(Traffic.class);
    private static final int TICK_SECONDS = 30;

    private final TrafficProperties properties;
    private final IntakeCallbacks intake;
    private final TransactionStore bank;
    private final PaymentMaker payments;
    private final RandomGenerator random;
    private final Clock clock;
    private final MeterRegistry meters;
    private final List<DemoPupil> families = DemoFamilies.pupils();
    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    Traffic(
            TrafficProperties properties,
            IntakeCallbacks intake,
            TransactionStore bank,
            PaymentMaker payments,
            RandomGenerator random,
            Clock clock,
            MeterRegistry meters) {
        this.properties = properties;
        this.intake = intake;
        this.bank = bank;
        this.payments = payments;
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
        double ticksPerHour = 3600.0 / TICK_SECONDS;
        if (random.nextDouble() < properties.paymentsPerHour() / ticksPerHour) {
            pay();
        }
        boolean branchOpen = !now.isBefore(LocalTime.of(9, 0)) && now.isBefore(LocalTime.of(16, 0));
        if (branchOpen && random.nextDouble() < properties.depositsPerDay() / (7 * ticksPerHour)) {
            deposit();
        }
    }

    void pay() {
        C2bNotification payment = payments.next();
        try {
            intake.send(payment);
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
        DemoPupil pupil = families.get(random.nextInt(families.size()));
        long amount = (50 + random.nextInt(151)) * 10_000L;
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
                "Demo traffic on: about {} M-Pesa payments an hour from {} to {}",
                properties.paymentsPerHour(),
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
