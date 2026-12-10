package com.jeffgicharu.karo.ledger.review;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * When the matching rules may apply a payment without a person.
 *
 * @param autoApplyConfidence the lowest confidence applied automatically
 * @param autoApplyMargin how far ahead of the runner-up the best suggestion must be
 */
@ConfigurationProperties("karo.matching")
public record MatchingProperties(Double autoApplyConfidence, Double autoApplyMargin) {

    public MatchingProperties {
        autoApplyConfidence = autoApplyConfidence != null ? autoApplyConfidence : 0.9;
        autoApplyMargin = autoApplyMargin != null ? autoApplyMargin : 0.2;
    }
}
