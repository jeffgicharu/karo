package com.jeffgicharu.karo.ledger.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.List;

/** The shape Claude must answer in. The SDK derives the JSON schema for structured output from it. */
public record AiAnswer(
        @JsonPropertyDescription("Who the payment is for. Empty when no candidate is clearly identified.")
        List<Share> shares,

        @JsonPropertyDescription("Probability from 0 to 1 that the shares are right.")
        double confidence,

        @JsonPropertyDescription("One or two plain sentences naming the evidence used, for the bursar to check.")
        String explanation) {

    public record Share(
            @JsonPropertyDescription("A candidate code from the list, such as S3.")
            String candidate,

            @JsonPropertyDescription("Shillings for this candidate, with two decimals.")
            double amount) {}
}
