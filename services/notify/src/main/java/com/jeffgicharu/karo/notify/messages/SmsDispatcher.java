package com.jeffgicharu.karo.notify.messages;

import com.jeffgicharu.karo.notify.sms.SmsRejectedException;
import com.jeffgicharu.karo.notify.sms.SmsSender;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.context.SmartLifecycle;

/**
 * Sends queued messages when they are due. A provider outage is retried with growing pauses (1, 5 and 15
 * minutes, then hourly), always respecting quiet hours; a message the provider refuses, such as one to an
 * invalid number, is not retried. Expired reminders are dropped rather than sent late.
 *
 * <p>Delivery is at least once: if the service stops between the provider accepting a message and Karo
 * recording it, the message is sent again when its lease runs out.
 */
public class SmsDispatcher extends AbstractHealthIndicator implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SmsDispatcher.class);
    private static final List<Duration> BACK_OFF =
            List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofHours(1));
    private static final Duration LEASE = Duration.ofMinutes(2);

    private final OutgoingMessages messages;
    private final SmsSender sender;
    private final String provider;
    private final QuietHours quietHours;
    private final NotifyProperties.Dispatch settings;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Semaphore inFlight;

    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    public SmsDispatcher(
            OutgoingMessages messages,
            SmsSender sender,
            String provider,
            QuietHours quietHours,
            NotifyProperties.Dispatch settings,
            Clock clock,
            MeterRegistry meters) {
        this.messages = messages;
        this.sender = sender;
        this.provider = provider;
        this.quietHours = quietHours;
        this.settings = settings;
        this.clock = clock;
        this.meters = meters;
        this.inFlight = new Semaphore(settings.concurrency());
    }

    /** One pass: sends what is due, up to a batch. Returns how many were sent. */
    public int runOnce() {
        List<OutgoingMessages.Due> due = messages.claimDue(clock.instant(), settings.batchSize(), LEASE);
        if (due.isEmpty()) {
            return 0;
        }
        var sent = new java.util.concurrent.atomic.AtomicInteger();
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var message : due) {
                workers.submit(() -> {
                    inFlight.acquireUninterruptibly();
                    try {
                        if (send(message)) {
                            sent.incrementAndGet();
                        }
                    } finally {
                        inFlight.release();
                    }
                });
            }
        }
        return sent.get();
    }

    private boolean send(OutgoingMessages.Due message) {
        Instant now = clock.instant();
        if (message.expiresAt() != null && now.isAfter(message.expiresAt())) {
            messages.finish(message.id(), "EXPIRED", "Not sent before it stopped being relevant");
            count(message.kind(), "expired");
            return false;
        }
        try {
            var receipt = sender.send(message.phone(), message.body());
            messages.sent(message.id(), provider, receipt, clock.instant());
            count(message.kind(), "sent");
            return true;
        } catch (SmsRejectedException e) {
            messages.finish(message.id(), "FAILED", e.getMessage());
            count(message.kind(), "rejected");
        } catch (RuntimeException e) {
            // SmsUnavailableException, or anything unexpected: worth another try.
            if (message.attempts() >= settings.maxAttempts()) {
                messages.finish(
                        message.id(), "FAILED", "Gave up after " + message.attempts() + " attempts: " + e.getMessage());
                count(message.kind(), "failed");
            } else {
                Duration pause = BACK_OFF.get(Math.min(message.attempts() - 1, BACK_OFF.size() - 1));
                messages.retryAt(message.id(), quietHours.earliest(message.kind(), now.plus(pause)), e.getMessage());
                count(message.kind(), "retrying");
                log.warn(
                        "SMS {} not sent (attempt {}), retrying in {}: {}",
                        message.id(),
                        message.attempts(),
                        pause,
                        e.getMessage());
            }
        }
        return false;
    }

    private void count(MessageKind kind, String outcome) {
        meters.counter("karo.notify.sms", "kind", kind.name(), "outcome", outcome)
                .increment();
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        var backlog = messages.backlog(clock.instant());
        builder.up()
                .withDetail("provider", provider)
                .withDetail("waiting", backlog.waiting())
                .withDetail("oldestDueWaitSeconds", backlog.oldestDueWait().toSeconds());
    }

    @Override
    public void start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("sms-dispatcher").daemon().factory());
        long interval = settings.pollInterval().toMillis();
        scheduler.scheduleWithFixedDelay(
                () -> {
                    try {
                        while (running && runOnce() >= settings.batchSize()) {
                            // A full batch means more are due: keep going without waiting.
                        }
                    } catch (RuntimeException e) {
                        log.warn("SMS dispatch pass failed", e);
                    }
                },
                interval,
                interval,
                TimeUnit.MILLISECONDS);
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        if (scheduler != null) {
            scheduler.shutdown();
            try {
                scheduler.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
