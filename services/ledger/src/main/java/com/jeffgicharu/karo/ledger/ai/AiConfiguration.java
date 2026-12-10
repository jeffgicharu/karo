package com.jeffgicharu.karo.ledger.ai;

import com.jeffgicharu.karo.ledger.application.MatchCandidates;
import com.jeffgicharu.karo.ledger.review.PaymentSuggestions;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class AiConfiguration {

    /** The real client only when a key is configured, so a missing key never breaks start-up. */
    @Bean
    @ConditionalOnMissingBean
    PaymentSuggester paymentSuggester(AiProperties properties) {
        if (!properties.usable()) {
            return (payment, candidates, matches) -> {
                throw new IllegalStateException("AI matching is off");
            };
        }
        return new ClaudeSuggester(properties);
    }

    /** Named so it appears as the {@code aiMatching} component in the ledger's health. */
    @Bean(name = "aiMatchingHealthIndicator")
    AiSuggestionWorker aiSuggestionWorker(
            PaymentSuggester suggester,
            AiProperties properties,
            AiSpend spend,
            MatchCandidates candidates,
            PaymentSuggestions suggestions,
            JdbcClient jdbc,
            TransactionTemplate transactions,
            MeterRegistry meters) {
        return new AiSuggestionWorker(
                suggester, properties, spend, candidates, suggestions, jdbc, transactions, meters);
    }
}
