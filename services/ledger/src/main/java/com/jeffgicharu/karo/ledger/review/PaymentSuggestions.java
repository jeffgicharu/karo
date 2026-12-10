package com.jeffgicharu.karo.ledger.review;

import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Stored suggestions for payments waiting in the review queue. */
@Repository
public class PaymentSuggestions {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public PaymentSuggestions(JdbcClient jdbc, JsonMapper json, Clock clock) {
        this.clock = clock;
        this.jdbc = jdbc;
        this.json = json;
    }

    public void save(UUID schoolId, UUID paymentId, Source source, List<Suggestion> suggestions) {
        int rank = 1;
        for (Suggestion suggestion : suggestions) {
            jdbc.sql("""
                            insert into payment_suggestion (id, school_id, payment_id, source, rank, confidence, shares, evidence,
                                                            created_at)
                            values (:id, :school, :payment, :source, :rank, :confidence, cast(:shares as jsonb),
                                    cast(:evidence as jsonb), :at)
                            on conflict (payment_id, source, rank) do nothing
                            """)
                    .param("id", UUID.randomUUID())
                    .param("at", java.sql.Timestamp.from(clock.instant()))
                    .param("school", schoolId)
                    .param("payment", paymentId)
                    .param("source", source.name())
                    .param("rank", rank++)
                    .param(
                            "confidence",
                            BigDecimal.valueOf(suggestion.confidence()).setScale(3, RoundingMode.HALF_UP))
                    .param("shares", json.writeValueAsString(suggestion.shares()))
                    .param("evidence", json.writeValueAsString(suggestion.evidence()))
                    .update();
        }
    }

    public List<StoredSuggestion> active(UUID schoolId, UUID paymentId) {
        return jdbc.sql("""
                        select id, source, confidence, shares, evidence, created_at from payment_suggestion
                        where school_id = :school and payment_id = :payment and dismissed_at is null
                        order by confidence desc, rank
                        """)
                .param("school", schoolId)
                .param("payment", paymentId)
                .query((rs, n) -> new StoredSuggestion(
                        rs.getObject("id", UUID.class),
                        Source.valueOf(rs.getString("source")),
                        rs.getBigDecimal("confidence").doubleValue(),
                        json.readValue(rs.getString("shares"), new TypeReference<List<Suggestion.Share>>() {}),
                        json.readValue(rs.getString("evidence"), new TypeReference<List<String>>() {}),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    public Optional<StoredSuggestion> find(UUID schoolId, UUID paymentId, UUID suggestionId) {
        return active(schoolId, paymentId).stream()
                .filter(s -> s.id().equals(suggestionId))
                .findFirst();
    }

    public boolean hasSuggestionsFrom(UUID paymentId, Source source) {
        return jdbc.sql("select count(*) from payment_suggestion where payment_id = :payment and source = :source")
                        .param("payment", paymentId)
                        .param("source", source.name())
                        .query(Long.class)
                        .single()
                > 0;
    }

    public boolean dismiss(UUID schoolId, UUID paymentId, UUID suggestionId, String by) {
        return jdbc.sql("""
                                update payment_suggestion set dismissed_at = :at, dismissed_by = :by
                                where id = :id and school_id = :school and payment_id = :payment and dismissed_at is null
                                """)
                        .param("by", by)
                        .param("at", java.sql.Timestamp.from(clock.instant()))
                        .param("id", suggestionId)
                        .param("school", schoolId)
                        .param("payment", paymentId)
                        .update()
                == 1;
    }

    /** Where a suggestion came from. */
    public enum Source {
        RULES,
        AI
    }

    public record StoredSuggestion(
            UUID id,
            Source source,
            double confidence,
            List<Suggestion.Share> shares,
            List<String> evidence,
            Instant createdAt) {}
}
