package com.jeffgicharu.karo.intake.adapter.in.bankfeed;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap.CreditDebit;
import com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap.GetTransactionsResponse;
import com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap.Transaction;
import com.jeffgicharu.karo.intake.application.PaymentIntake;
import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import com.jeffgicharu.karo.intake.domain.PayerPhone;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.ws.WebServiceException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Polls the bank's statement feed for each configured account and turns new credits into payments. The
 * feed is read with a cursor (the last sequence number seen), saved after each page, so a restart resumes
 * where it stopped. Transactions are identified by the bank's transaction ID, so re-reading is harmless.
 *
 * <p>Reported as the {@code bankFeed} health component: UP after a successful poll, UNKNOWN when disabled or
 * failing, never DOWN, because the other payment channels keep working without it.
 */
class BankFeedPoller extends AbstractHealthIndicator implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(BankFeedPoller.class);
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final int MAX_PAGES_PER_POLL = 20;

    private final BankFeedClient bank;
    private final BankFeedProperties properties;
    private final PaymentIntake intake;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final AtomicReference<Instant> lastSuccess = new AtomicReference<>();
    private final AtomicReference<String> lastError = new AtomicReference<>();

    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    BankFeedPoller(
            BankFeedClient bank,
            BankFeedProperties properties,
            PaymentIntake intake,
            JdbcClient jdbc,
            JsonMapper json) {
        this.bank = bank;
        this.properties = properties;
        this.intake = intake;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Polls every account once. Returns how many new payments were recorded. */
    int pollOnce() {
        int recorded = 0;
        for (String account : properties.accounts()) {
            try {
                recorded += pollAccount(account);
                lastSuccess.set(Instant.now());
                lastError.set(null);
            } catch (WebServiceException | IllegalStateException e) {
                lastError.set(e.getClass().getSimpleName() + ": " + e.getMessage());
                jdbc.sql(
                                "update bank_feed_cursor set last_error = :error, last_polled_at = now() where account_number = :a")
                        .param("error", lastError.get())
                        .param("a", account)
                        .update();
                log.warn("Bank feed poll failed for account {}: {}", account, e.getMessage());
            }
        }
        return recorded;
    }

    private int pollAccount(String account) {
        jdbc.sql("insert into bank_feed_cursor (account_number) values (:a) on conflict do nothing")
                .param("a", account)
                .update();
        long cursor = jdbc.sql("select last_sequence from bank_feed_cursor where account_number = :a")
                .param("a", account)
                .query(Long.class)
                .single();
        int recorded = 0;
        for (int page = 0; page < MAX_PAGES_PER_POLL; page++) {
            GetTransactionsResponse response = bank.transactionsAfter(account, cursor, properties.pageSize());
            for (Transaction transaction : response.getTransaction()) {
                if (transaction.getCreditDebit() == CreditDebit.CR
                        && intake.accept(toPayment(account, transaction)) == PaymentIntake.Outcome.ACCEPTED) {
                    recorded++;
                }
                cursor = Math.max(cursor, transaction.getSequence());
            }
            jdbc.sql("""
                            update bank_feed_cursor set last_sequence = :cursor, last_polled_at = now(), last_error = null
                            where account_number = :a
                            """).param("cursor", cursor).param("a", account).update();
            if (!response.isHasMore()) {
                break;
            }
        }
        return recorded;
    }

    private IncomingPayment toPayment(String account, Transaction t) {
        LocalDate valueDate = LocalDate.of(
                t.getValueDate().getYear(),
                t.getValueDate().getMonth(),
                t.getValueDate().getDay());
        String reference =
                t.getDepositorReference() != null && !t.getDepositorReference().isBlank()
                        ? t.getDepositorReference()
                        : t.getNarrative();
        return new IncomingPayment(
                PaymentChannel.BANK_FEED,
                account,
                t.getTransactionId(),
                reference,
                t.getAmount().movePointRight(2).longValueExact(),
                t.getCurrency() == null ? "KES" : t.getCurrency(),
                valueDate.atTime(12, 0).atZone(NAIROBI).toInstant(),
                t.getDepositorName(),
                PayerPhone.parse(t.getDepositorPhone()),
                t.getNarrative(),
                json.writeValueAsString(t));
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        if (!properties.enabled()) {
            builder.status(Status.UNKNOWN).withDetail("state", "DISABLED");
            return;
        }
        Instant success = lastSuccess.get();
        boolean recent = success != null
                && success.isAfter(Instant.now().minus(properties.pollInterval().multipliedBy(4)));
        if (recent && lastError.get() == null) {
            builder.up().withDetail("lastPolledAt", success);
        } else {
            builder.status(Status.UNKNOWN).withDetail("state", success == null ? "NOT_YET_POLLED" : "FAILING");
        }
    }

    @Override
    public void start() {
        if (!properties.enabled() || properties.accounts().isEmpty()) {
            log.info("Bank feed polling is disabled");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("bank-feed").daemon().factory());
        long interval = properties.pollInterval().toMillis();
        scheduler.scheduleWithFixedDelay(
                () -> {
                    try {
                        int recorded = pollOnce();
                        if (recorded > 0) {
                            log.info("Bank feed recorded {} new payments", recorded);
                        }
                    } catch (RuntimeException e) {
                        log.warn("Bank feed poll failed", e);
                    }
                },
                interval / 2,
                interval,
                TimeUnit.MILLISECONDS);
        running = true;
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
