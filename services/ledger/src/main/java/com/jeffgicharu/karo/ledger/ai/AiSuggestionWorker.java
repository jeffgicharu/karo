package com.jeffgicharu.karo.ledger.ai;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.jeffgicharu.karo.ledger.application.MatchCandidates;
import com.jeffgicharu.karo.ledger.domain.matching.AccountReferences;
import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.PaymentClues;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import com.jeffgicharu.karo.ledger.review.PaymentSuggestions;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends payments the rules could not place to the AI assistant, a few at a time in the background, and keeps
 * its suggestions for the bursar. It never applies anything itself.
 *
 * <p>Only payments the rules could not place are sent: no automatic match, and no rules suggestion of 0.6 or
 * more. Guards, in the order they are checked: the kill switch (disabled, or no key); the monthly budget, from
 * recorded token costs; the hourly rate limit. A payment is asked about once; if the call failed, it may be
 * retried after six hours. A payment that looks exactly like a recent one (same school, normalised reference
 * and narrative, payer phone and amount) reuses that answer for free.
 */
class AiSuggestionWorker extends AbstractHealthIndicator implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(AiSuggestionWorker.class);

    /** Up to this many active students, every one is a candidate; beyond it, only those the clues point at. */
    static final int SMALL_SCHOOL = 80;

    /** The assistant is asked only when the rules could not offer a suggestion at least this good. */
    static final java.math.BigDecimal RULES_GOOD_ENOUGH = new java.math.BigDecimal("0.6");

    private final PaymentSuggester suggester;
    private final AiProperties properties;
    private final AiSpend spend;
    private final MatchCandidates candidates;
    private final PaymentSuggestions suggestions;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final MeterRegistry meters;

    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    AiSuggestionWorker(
            PaymentSuggester suggester,
            AiProperties properties,
            AiSpend spend,
            MatchCandidates candidates,
            PaymentSuggestions suggestions,
            JdbcClient jdbc,
            TransactionTemplate transactions,
            MeterRegistry meters) {
        this.suggester = suggester;
        this.properties = properties;
        this.spend = spend;
        this.candidates = candidates;
        this.suggestions = suggestions;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.meters = meters;
    }

    /** One pass over waiting payments. Returns how many got a new suggestion. */
    int runOnce() {
        if (!properties.usable()) {
            return 0;
        }
        int suggested = 0;
        for (Waiting payment : waiting()) {
            if (spend.thisMonth().compareTo(properties.monthlyBudgetUsd()) >= 0) {
                log.info("AI matching paused: this month's budget of US${} is used up", properties.monthlyBudgetUsd());
                break;
            }
            if (spend.callsInLastHour() >= properties.maxCallsPerHour()) {
                break;
            }
            try {
                if (handle(payment)) {
                    suggested++;
                }
            } catch (RateLimitException e) {
                log.warn("Anthropic rate limit reached; AI matching will try again later");
                failed(payment);
                break;
            } catch (AnthropicServiceException e) {
                log.warn("AI suggestion failed for payment {}: HTTP {}", payment.id(), e.statusCode());
                failed(payment);
            } catch (RuntimeException e) {
                log.warn("AI suggestion failed for payment {}", payment.id(), e);
                failed(payment);
            }
        }
        return suggested;
    }

    private boolean handle(Waiting payment) {
        if (reuseEarlierAnswer(payment)) {
            count("reused");
            return true;
        }
        List<CandidateStudent> pool = candidatePool(payment);
        if (pool.isEmpty()) {
            spend.record(payment.schoolId(), payment.id(), payment.fingerprint(), "NO_MATCH", null, BigDecimal.ZERO);
            return false;
        }
        Set<UUID> phoneMatches = payment.phoneHash() == null
                ? Set.of()
                : pool.stream()
                        .filter(c -> c.guardians().stream()
                                .anyMatch(g -> payment.phoneHash().equals(g.phoneHash())))
                        .map(CandidateStudent::studentId)
                        .collect(Collectors.toSet());
        var result = suggester.suggest(payment.facts(), pool, phoneMatches);
        BigDecimal cost = result.usage().costUsd(properties.pricing());
        transactions.executeWithoutResult(status -> {
            result.suggestion()
                    .ifPresent(suggestion -> suggestions.save(
                            payment.schoolId(), payment.id(), PaymentSuggestions.Source.AI, List.of(suggestion)));
            spend.record(
                    payment.schoolId(),
                    payment.id(),
                    payment.fingerprint(),
                    result.outcome().name(),
                    result.usage(),
                    cost);
        });
        meters.counter("karo.ai.cost.usd").increment(cost.doubleValue());
        count(result.outcome().name().toLowerCase(Locale.ROOT));
        return result.outcome() == ClaudeSuggester.Outcome.SUGGESTED;
    }

    private boolean reuseEarlierAnswer(Waiting payment) {
        Optional<UUID> earlier = spend.previouslySuggested(payment.fingerprint(), payment.id());
        if (earlier.isEmpty()) {
            return false;
        }
        var answer = suggestions.active(payment.schoolId(), earlier.get()).stream()
                .filter(s -> s.source() == PaymentSuggestions.Source.AI)
                .findFirst();
        if (answer.isEmpty()) {
            return false;
        }
        var s = answer.get();
        transactions.executeWithoutResult(status -> {
            suggestions.save(
                    payment.schoolId(),
                    payment.id(),
                    PaymentSuggestions.Source.AI,
                    List.of(new Suggestion(s.shares(), s.confidence(), s.evidence())));
            spend.record(payment.schoolId(), payment.id(), payment.fingerprint(), "REUSED", null, BigDecimal.ZERO);
        });
        return true;
    }

    private void failed(Waiting payment) {
        spend.record(payment.schoolId(), payment.id(), payment.fingerprint(), "ERROR", null, BigDecimal.ZERO);
    }

    private List<CandidateStudent> candidatePool(Waiting payment) {
        long size = jdbc.sql("select count(*) from student where school_id = :school and status = 'ACTIVE'")
                .param("school", payment.schoolId())
                .query(Long.class)
                .single();
        if (size <= SMALL_SCHOOL) {
            return candidates.everyStudent(payment.schoolId(), SMALL_SCHOOL);
        }
        var clues = PaymentClues.of(
                payment.facts().accountReference(),
                payment.facts().narrative(),
                payment.facts().payerName(),
                null,
                payment.phoneHash(),
                payment.facts().amountMinor());
        return candidates.candidatesFor(payment.schoolId(), clues);
    }

    private List<Waiting> waiting() {
        return jdbc.sql("""
                        select p.id, p.school_id, p.channel, p.account_reference, p.narrative, p.payer_name,
                               p.payer_phone_hash, p.amount_minor
                        from payment p
                        where p.status = 'UNMATCHED' and p.school_id is not null
                          and p.received_at > now() - interval '14 days'
                          and not exists (select 1 from ai_call c where c.payment_id = p.id
                                          and (c.outcome <> 'ERROR' or c.called_at > now() - interval '6 hours'))
                          and not exists (select 1 from payment_suggestion s where s.payment_id = p.id
                                          and s.source = 'RULES' and s.confidence >= :rulesGoodEnough
                                          and s.dismissed_at is null)
                        order by p.received_at
                        limit :batch
                        """)
                .param("batch", properties.batchSize())
                .param("rulesGoodEnough", RULES_GOOD_ENOUGH)
                .query((rs, n) -> {
                    var facts = new SuggestionPrompt.PaymentFacts(
                            rs.getString("channel"),
                            rs.getString("account_reference"),
                            rs.getString("narrative"),
                            rs.getString("payer_name"),
                            rs.getLong("amount_minor"));
                    UUID school = rs.getObject("school_id", UUID.class);
                    String phoneHash = rs.getString("payer_phone_hash");
                    return new Waiting(
                            rs.getObject("id", UUID.class),
                            school,
                            facts,
                            phoneHash,
                            fingerprint(school, facts, phoneHash));
                })
                .list();
    }

    static String fingerprint(UUID school, SuggestionPrompt.PaymentFacts facts, String phoneHash) {
        String key = school + "|" + AccountReferences.normalise(facts.accountReference()) + "|"
                + AccountReferences.normalise(facts.narrative()) + "|" + phoneHash + "|" + facts.amountMinor();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void count(String outcome) {
        meters.counter("karo.ai.suggestions", "outcome", outcome).increment();
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        if (!properties.usable()) {
            builder.status(Status.UNKNOWN).withDetail("state", "DISABLED");
            return;
        }
        BigDecimal used = spend.thisMonth();
        if (used.compareTo(properties.monthlyBudgetUsd()) >= 0) {
            builder.status(Status.UNKNOWN).withDetail("state", "BUDGET_USED");
        } else {
            builder.up();
        }
        builder.withDetail("model", properties.model())
                .withDetail("spentThisMonthUsd", used)
                .withDetail("budgetUsd", properties.monthlyBudgetUsd());
    }

    @Override
    public void start() {
        if (!properties.usable()) {
            log.info("AI matching is off");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("ai-matching").daemon().factory());
        long interval = properties.pollInterval().toMillis();
        scheduler.scheduleWithFixedDelay(
                () -> {
                    try {
                        runOnce();
                    } catch (RuntimeException e) {
                        log.warn("AI matching pass failed", e);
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
            scheduler.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    record Waiting(UUID id, UUID schoolId, SuggestionPrompt.PaymentFacts facts, String phoneHash, String fingerprint) {}
}
