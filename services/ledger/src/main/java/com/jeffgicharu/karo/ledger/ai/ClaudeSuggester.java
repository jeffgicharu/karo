package com.jeffgicharu.karo.ledger.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonSchemaLocalValidation;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlockParam;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.anthropic.models.beta.messages.StructuredMessage;
import com.anthropic.models.beta.messages.StructuredOutputConfig;
import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Asks Claude which student a payment is for, through the Anthropic Java SDK.
 *
 * <ul>
 *   <li>The answer comes back as structured output in the {@link AiAnswer} shape; nothing is parsed from free
 *       text.
 *   <li>Effort is set to low explicitly: it is a short judgement, and the model's default is medium.
 *   <li>Server-side refusal fallbacks are on, and the stop reason is checked before reading the answer.
 *   <li>The instructions are a cached system prompt; only the payment and candidates change per call.
 *   <li>The answer is checked against the candidate list and the payment amount before anything is kept.
 * </ul>
 */
public class ClaudeSuggester implements PaymentSuggester, AutoCloseable {

    private final AnthropicClient client;
    private final AiProperties properties;

    public ClaudeSuggester(AiProperties properties) {
        var builder =
                AnthropicOkHttpClient.builder().apiKey(properties.apiKey()).maxRetries(2);
        if (properties.workspaceId() != null && !properties.workspaceId().isBlank()) {
            builder.putHeader("anthropic-workspace-id", properties.workspaceId());
        }
        this.client = builder.build();
        this.properties = properties;
    }

    @Override
    public Result suggest(
            SuggestionPrompt.PaymentFacts payment, List<CandidateStudent> candidates, Set<UUID> payerPhoneMatches) {
        var rendered = SuggestionPrompt.render(payment, candidates, payerPhoneMatches);
        var params = MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(8_000L)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .outputConfig(new StructuredOutputConfig.Builder<AiAnswer>()
                        .format(AiAnswer.class, JsonSchemaLocalValidation.YES)
                        .effort(BetaOutputConfig.Effort.LOW)
                        .build())
                .systemOfBetaTextBlockParams(List.of(BetaTextBlockParam.builder()
                        .text(SuggestionPrompt.SYSTEM)
                        .cacheControl(BetaCacheControlEphemeral.builder().build())
                        .build()))
                .addUserMessage(rendered.text())
                .build();
        StructuredMessage<AiAnswer> response = client.beta().messages().create(params);
        var usage = response.rawMessage().usage();
        Usage spent = new Usage(
                response.model().asString(),
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadInputTokens().orElse(0L),
                usage.cacheCreationInputTokens().orElse(0L));
        Optional<BetaStopReason> stop = response.stopReason();
        if (stop.isPresent() && stop.get().equals(BetaStopReason.REFUSAL)) {
            return new Result(Outcome.REFUSED, Optional.empty(), spent);
        }
        Optional<AiAnswer> answer = response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(text -> text.text())
                .findFirst();
        if (answer.isEmpty()) {
            return new Result(Outcome.INVALID, Optional.empty(), spent);
        }
        return check(answer.get(), rendered, payment.amountMinor(), spent);
    }

    /** Keeps an answer only if every code is a real candidate and the shares fit inside the payment. */
    static Result check(AiAnswer answer, SuggestionPrompt.Rendered rendered, long paymentMinor, Usage spent) {
        if (answer.shares() == null || answer.shares().isEmpty()) {
            return new Result(Outcome.NO_MATCH, Optional.empty(), spent);
        }
        List<Suggestion.Share> shares = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        long total = 0;
        for (AiAnswer.Share share : answer.shares()) {
            CandidateStudent student = rendered.codes()
                    .get(share.candidate() == null ? "" : share.candidate().strip());
            long minor = BigDecimal.valueOf(share.amount())
                    .movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValue();
            if (student == null || minor <= 0 || !seen.add(student.studentId())) {
                return new Result(Outcome.INVALID, Optional.empty(), spent);
            }
            total += minor;
            shares.add(new Suggestion.Share(student.studentId(), student.admissionNumber(), student.fullName(), minor));
        }
        if (total > paymentMinor) {
            return new Result(Outcome.INVALID, Optional.empty(), spent);
        }
        // Never presented as certain: AI suggestions always wait for a person.
        double confidence = Math.max(0, Math.min(0.95, answer.confidence()));
        String explanation =
                answer.explanation() == null || answer.explanation().isBlank()
                        ? "Suggested by the AI assistant"
                        : answer.explanation().strip();
        return new Result(
                Outcome.SUGGESTED, Optional.of(new Suggestion(shares, confidence, List.of(explanation))), spent);
    }

    @Override
    public void close() {
        client.close();
    }

    public enum Outcome {
        SUGGESTED,
        NO_MATCH,
        REFUSED,
        INVALID
    }

    public record Usage(
            String model, long inputTokens, long outputTokens, long cacheReadTokens, long cacheWriteTokens) {

        public BigDecimal costUsd(AiProperties.Pricing pricing) {
            BigDecimal million = BigDecimal.valueOf(1_000_000);
            return BigDecimal.valueOf(inputTokens)
                    .multiply(pricing.input())
                    .add(BigDecimal.valueOf(outputTokens).multiply(pricing.output()))
                    .add(BigDecimal.valueOf(cacheReadTokens).multiply(pricing.cacheRead()))
                    .add(BigDecimal.valueOf(cacheWriteTokens).multiply(pricing.cacheWrite()))
                    .divide(million, 6, RoundingMode.HALF_UP);
        }
    }

    public record Result(Outcome outcome, Optional<Suggestion> suggestion, Usage usage) {}
}
