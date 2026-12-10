package com.jeffgicharu.karo.ledger.ai;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The AI matching assistant. Off unless enabled and given a key; Karo works fully without it.
 *
 * @param apiKey an Anthropic API key scoped to Karo's own workspace, with its own spend limit
 * @param workspaceId optional; only needed for keys not scoped to one workspace
 * @param model the Claude model to ask
 * @param maxCallsPerHour a hard rate limit across all schools
 * @param monthlyBudgetUsd calls stop for the rest of the month once recorded spend reaches this; kept below
 *     the workspace's own limit so Karo stops before Anthropic refuses
 * @param pricing US dollars per million tokens, for the model above
 */
@ConfigurationProperties("karo.ai")
public record AiProperties(
        boolean enabled,
        String apiKey,
        String workspaceId,
        String model,
        Integer maxCallsPerHour,
        BigDecimal monthlyBudgetUsd,
        Integer batchSize,
        Duration pollInterval,
        Pricing pricing) {

    public AiProperties {
        model = model != null && !model.isBlank() ? model : "claude-opus-5-5";
        maxCallsPerHour = maxCallsPerHour != null ? maxCallsPerHour : 20;
        monthlyBudgetUsd = monthlyBudgetUsd != null ? monthlyBudgetUsd : new BigDecimal("4.00");
        batchSize = batchSize != null ? batchSize : 5;
        pollInterval = pollInterval != null ? pollInterval : Duration.ofMinutes(1);
        pricing = pricing != null ? pricing : new Pricing(null, null, null, null);
    }

    public boolean usable() {
        return enabled && apiKey != null && !apiKey.isBlank();
    }

    /** Claude Opus 5.5 list prices by default. */
    public record Pricing(BigDecimal input, BigDecimal output, BigDecimal cacheWrite, BigDecimal cacheRead) {
        public Pricing {
            input = input != null ? input : new BigDecimal("4.00");
            output = output != null ? output : new BigDecimal("20.00");
            cacheWrite = cacheWrite != null ? cacheWrite : new BigDecimal("5.00");
            cacheRead = cacheRead != null ? cacheRead : new BigDecimal("0.20");
        }
    }
}
