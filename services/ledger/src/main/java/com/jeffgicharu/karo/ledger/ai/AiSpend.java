package com.jeffgicharu.karo.ledger.ai;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The record of AI calls, from which the monthly budget and hourly rate limit are enforced. */
@Repository
public class AiSpend {

    private final JdbcClient jdbc;

    public AiSpend(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Recorded spend in the current calendar month (UTC), in US dollars. */
    public BigDecimal thisMonth() {
        Instant start = YearMonth.now(ZoneOffset.UTC).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return jdbc.sql("select coalesce(sum(cost_usd), 0) from ai_call where called_at >= :start")
                .param("start", Timestamp.from(start))
                .query(BigDecimal.class)
                .single();
    }

    /** Calls that reached the model in the last hour; reused answers do not count. */
    public long callsInLastHour() {
        return jdbc.sql(
                        "select count(*) from ai_call where called_at > now() - interval '1 hour' and outcome <> 'REUSED'")
                .query(Long.class)
                .single();
    }

    public void record(
            UUID schoolId,
            UUID paymentId,
            String fingerprint,
            String outcome,
            ClaudeSuggester.Usage usage,
            BigDecimal cost) {
        jdbc.sql("""
                        insert into ai_call (id, school_id, payment_id, fingerprint, model, outcome, input_tokens,
                                             output_tokens, cache_read_tokens, cache_write_tokens, cost_usd)
                        values (:id, :school, :payment, :fingerprint, :model, :outcome, :input, :output, :cacheRead,
                                :cacheWrite, :cost)
                        """)
                .param("id", UUID.randomUUID())
                .param("school", schoolId)
                .param("payment", paymentId)
                .param("fingerprint", fingerprint)
                .param("model", usage == null ? null : usage.model())
                .param("outcome", outcome)
                .param("input", usage == null ? 0 : usage.inputTokens())
                .param("output", usage == null ? 0 : usage.outputTokens())
                .param("cacheRead", usage == null ? 0 : usage.cacheReadTokens())
                .param("cacheWrite", usage == null ? 0 : usage.cacheWriteTokens())
                .param("cost", cost)
                .update();
    }

    /** A recent payment that looked the same and got a suggestion, whose answer can be reused for free. */
    public Optional<UUID> previouslySuggested(String fingerprint, UUID excludingPayment) {
        return jdbc.sql("""
                        select payment_id from ai_call
                        where fingerprint = :fingerprint and outcome = 'SUGGESTED' and payment_id <> :payment
                          and called_at > now() - interval '30 days'
                        order by called_at desc limit 1
                        """)
                .param("fingerprint", fingerprint)
                .param("payment", excludingPayment)
                .query(UUID.class)
                .optional();
    }
}
