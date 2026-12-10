package com.jeffgicharu.karo.intake.adapter.out.daraja;

import com.jeffgicharu.karo.intake.adapter.in.mpesa.DarajaProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.web.client.RestClientException;

/**
 * Keeps intake's callback URLs registered with Daraja: once shortly after start-up, then every six hours.
 * Sandbox paybills are shared between developers, so someone else's registration can replace ours at any
 * time. The outcome is reported as the {@code daraja} health component: registered, rejected (with Daraja's
 * error code) or unreachable.
 *
 * <p>The component is never DOWN. A failed registration does not stop intake accepting payments from bank
 * files or the bank feed, so it reports UNKNOWN, which the overall health status ignores. Karo never calls
 * Daraja's payment simulator on a schedule; see {@link DarajaClient#simulatePayment}.
 */
public class DarajaRegistration extends AbstractHealthIndicator implements ApplicationRunner, DisposableBean {

    static final Duration INTERVAL = Duration.ofHours(6);

    /** After a failure, try again sooner: Daraja's sandbox is often briefly unavailable. */
    static final List<Duration> RETRIES = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30));

    /** Daraja's code for "Service is currently unreachable", common in the sandbox. */
    static final String SANDBOX_UNAVAILABLE = "500.003.1001";

    /** Reported when Safaricom answered that its sandbox is unavailable, so the status page can say so. */
    static final Status UNAVAILABLE = new Status("SANDBOX_UNAVAILABLE", "Safaricom's sandbox is unavailable");

    private static final Logger log = LoggerFactory.getLogger(DarajaRegistration.class);

    private final DarajaClient daraja;
    private final DarajaProperties properties;
    private final AtomicReference<Outcome> last = new AtomicReference<>();
    private ScheduledExecutorService scheduler;

    public DarajaRegistration(DarajaClient daraja, DarajaProperties properties) {
        this.daraja = daraja;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.registerOnStartup() || !properties.credentialsConfigured()) {
            log.info("Daraja C2B registration skipped: not enabled or no credentials");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("daraja-registration").daemon().factory());
        scheduler.schedule(() -> registerAndReschedule(0), 10, TimeUnit.SECONDS);
    }

    private void registerAndReschedule(int failuresSoFar) {
        Outcome outcome = register();
        boolean ok = outcome.state() == State.REGISTERED;
        int failures = ok ? 0 : failuresSoFar + 1;
        Duration next = ok || failures > RETRIES.size() ? INTERVAL : RETRIES.get(failures - 1);
        if (!scheduler.isShutdown()) {
            scheduler.schedule(() -> registerAndReschedule(failures), next.toSeconds(), TimeUnit.SECONDS);
        }
    }

    /** Registers once and records the outcome. */
    Outcome register() {
        Outcome outcome;
        try {
            var response = daraja.registerCallbacks();
            if (response.success()) {
                outcome = new Outcome(State.REGISTERED, response.code(), response.description(), Instant.now());
                log.info("Registered C2B callbacks for paybill {} with Daraja", properties.shortCode());
            } else {
                outcome = new Outcome(State.REJECTED, response.code(), response.description(), Instant.now());
                log.warn(
                        "Daraja rejected C2B registration for paybill {}: HTTP {} code {} {}",
                        properties.shortCode(),
                        response.httpStatus(),
                        response.code(),
                        response.description());
            }
        } catch (RestClientException | IllegalStateException e) {
            outcome = new Outcome(State.UNREACHABLE, null, e.getClass().getSimpleName(), Instant.now());
            log.warn("Daraja unreachable during C2B registration: {}", e.getMessage());
        }
        last.set(outcome);
        return outcome;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        Outcome outcome = last.get();
        if (outcome == null) {
            builder.status(Status.UNKNOWN)
                    .withDetail("state", properties.credentialsConfigured() ? "PENDING" : "NOT_CONFIGURED");
            return;
        }
        if (outcome.state() == State.REGISTERED) {
            builder.up();
        } else if (SANDBOX_UNAVAILABLE.equals(outcome.code())) {
            builder.status(UNAVAILABLE);
        } else {
            builder.status(Status.UNKNOWN);
        }
        builder.withDetail("state", outcome.state())
                .withDetail("paybill", properties.shortCode())
                .withDetail("checkedAt", outcome.at());
        if (outcome.code() != null && outcome.state() != State.REGISTERED) {
            builder.withDetail("errorCode", outcome.code());
        }
    }

    @Override
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    enum State {
        REGISTERED,
        REJECTED,
        UNREACHABLE
    }

    record Outcome(State state, String code, String description, Instant at) {}
}
