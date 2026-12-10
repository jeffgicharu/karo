package com.jeffgicharu.karo.ledger.evaluation;

import com.jeffgicharu.karo.ledger.ai.AiProperties;
import com.jeffgicharu.karo.ledger.ai.ClaudeSuggester;
import com.jeffgicharu.karo.ledger.ai.SuggestionPrompt;
import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Measures the AI assistant on the same labelled cases as the rules, against the real Claude API. Costs money,
 * so it runs only on request ({@code ./gradlew :services:ledger:aiEval}) with KARO_ANTHROPIC_KEY set, and in
 * CI only when started by hand. Writes build/reports/matching-eval/ai.md and ai.json.
 */
@Tag("ai-eval")
class AiEvaluation {

    @Test
    void measuresHowOftenTheAssistantNamesTheRightStudents() throws Exception {
        String key = System.getenv("KARO_ANTHROPIC_KEY");
        Assumptions.assumeTrue(key != null && !key.isBlank(), "KARO_ANTHROPIC_KEY is not set");
        String model = System.getenv().getOrDefault("KARO_AI_MODEL", "claude-opus-5-5");
        var properties = new AiProperties(
                true, key, System.getenv("KARO_ANTHROPIC_WORKSPACE_ID"), model, null, null, null, null, null);
        MatchingEvalSet set = MatchingEvalSet.load();

        int right = 0;
        int wrongGuess = 0;
        int abstainedWrongly = 0;
        BigDecimal cost = BigDecimal.ZERO;
        List<String> rows = new ArrayList<>();
        List<String> records = new ArrayList<>();
        try (var claude = new ClaudeSuggester(properties)) {
            for (MatchingEvalSet.Case c : set.cases) {
                Set<UUID> phoneMatches = c.payerPhoneHash() == null
                        ? Set.of()
                        : set.students.stream()
                                .filter(s -> s.guardians().stream()
                                        .anyMatch(g -> c.payerPhoneHash().equals(g.phoneHash())))
                                .map(CandidateStudent::studentId)
                                .collect(Collectors.toSet());
                var facts = new SuggestionPrompt.PaymentFacts(
                        "MPESA_C2B", c.reference(), c.narrative(), c.payerName(), c.amountMinor());
                var result = claude.suggest(facts, set.students, phoneMatches);
                cost = cost.add(result.usage().costUsd(properties.pricing()));
                Set<String> named = result.suggestion()
                        .map(s -> s.shares().stream()
                                .map(Suggestion.Share::admissionNumber)
                                .collect(Collectors.toSet()))
                        .orElse(Set.of());
                boolean isRight = c.isRight(named);
                if (isRight) {
                    right++;
                } else if (named.isEmpty()) {
                    abstainedWrongly++;
                } else {
                    wrongGuess++;
                }
                String confidence = result.suggestion()
                        .map(s -> "%.2f".formatted(s.confidence()))
                        .orElse("-");
                rows.add("| %s | %s | %s | %s | %s |"
                        .formatted(
                                c.id(),
                                c.note(),
                                named.isEmpty() ? "none" : String.join(" + ", named),
                                confidence,
                                isRight ? "yes" : "no"));
                records.add("{\"case\":\"%s\",\"outcome\":\"%s\",\"right\":%s,\"inputTokens\":%d,\"outputTokens\":%d}"
                        .formatted(
                                c.id(),
                                result.outcome(),
                                isRight,
                                result.usage().inputTokens(),
                                result.usage().outputTokens()));
            }
        }
        int total = set.cases.size();
        double accuracy = 100.0 * right / total;
        String report = """
                # AI assistant on the evaluation set

                Model: %s. %d labelled cases. Right: %d (%.0f%%). Named the wrong student: %d. Gave no answer \
                where one was expected: %d. Cost of the run: US$%s.

                A wrong guess is the costly error, since a bursar might accept it; no answer only leaves the payment \
                in the queue. Suggestions are never applied without a person.

                | Case | What it tests | Suggested | Confidence | Right |
                |---|---|---|---|---|
                %s
                """.formatted(
                        model,
                        total,
                        right,
                        accuracy,
                        wrongGuess,
                        abstainedWrongly,
                        cost.setScale(4, java.math.RoundingMode.HALF_UP),
                        String.join("\n", rows));
        Path out = Path.of("build/reports/matching-eval");
        Files.createDirectories(out);
        Files.writeString(out.resolve("ai.md"), report);
        Files.writeString(
                out.resolve("ai.json"),
                "{\"model\":\"%s\",\"cases\":%d,\"right\":%d,\"wrongGuesses\":%d,\"costUsd\":%s,\"results\":[%s]}"
                        .formatted(model, total, right, wrongGuess, cost.toPlainString(), String.join(",", records)));
        System.out.printf(
                "AI matching accuracy: %d/%d (%.0f%%), wrong guesses %d, cost US$%s%n",
                right, total, accuracy, wrongGuess, cost);
    }
}
