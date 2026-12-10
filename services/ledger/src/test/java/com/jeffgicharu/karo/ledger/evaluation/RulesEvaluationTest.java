package com.jeffgicharu.karo.ledger.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.ledger.domain.matching.MatchingEngine;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Measures the matching rules on the labelled evaluation set, on every build. The bar that must never move:
 * nothing is applied automatically to the wrong student. Accuracy of the top suggestion is reported in
 * build/reports/matching-eval/rules.md.
 */
class RulesEvaluationTest {

    /** The production thresholds; see MatchingProperties. */
    static final double AUTO_APPLY = 0.9;

    static final double MARGIN = 0.2;

    @Test
    void neverAppliesAPaymentToTheWrongStudentAndReportsAccuracy() throws Exception {
        MatchingEvalSet set = MatchingEvalSet.load();
        MatchingEngine engine = new MatchingEngine();
        int autoRight = 0;
        int autoWrong = 0;
        int topRight = 0;
        List<String> rows = new ArrayList<>();
        for (MatchingEvalSet.Case c : set.cases) {
            List<Suggestion> ranked = engine.suggest(c.clues(), set.students);
            Set<String> top = ranked.isEmpty() ? Set.of() : admissionNumbers(ranked.getFirst());
            double runnerUp = ranked.size() > 1 ? ranked.get(1).confidence() : 0;
            boolean named = !ranked.isEmpty() && ranked.getFirst().confidence() >= 1.0 && runnerUp < 1.0;
            // The same rule as PaymentMatching.
            boolean auto = !ranked.isEmpty()
                    && !ranked.getFirst().isSplit()
                    && ranked.getFirst().confidence() >= AUTO_APPLY
                    && (named || ranked.getFirst().confidence() - runnerUp >= MARGIN);
            boolean right = c.isRight(top);
            if (auto && right) {
                autoRight++;
            } else if (auto) {
                autoWrong++;
            }
            if (right) {
                topRight++;
            }
            rows.add("| %s | %s | %s | %s | %s |"
                    .formatted(
                            c.id(),
                            c.note(),
                            top.isEmpty() ? "none" : String.join(" + ", top),
                            auto ? "applied" : "queued",
                            right ? "yes" : "no"));
        }
        int total = set.cases.size();
        String report = """
                # Matching rules on the evaluation set

                %d labelled cases. Applied automatically: %d (wrong: %d). Top suggestion right: %d of %d (%.0f%%).

                | Case | What it tests | Top suggestion | Decision | Right |
                |---|---|---|---|---|
                %s
                """.formatted(
                        total,
                        autoRight + autoWrong,
                        autoWrong,
                        topRight,
                        total,
                        100.0 * topRight / total,
                        String.join("\n", rows));
        Path out = Path.of("build/reports/matching-eval");
        Files.createDirectories(out);
        Files.writeString(out.resolve("rules.md"), report);

        assertThat(autoWrong)
                .as("payments applied automatically to the wrong student")
                .isZero();
        assertThat(topRight)
                .as("the rules' top suggestion is right for most cases")
                .isGreaterThanOrEqualTo(total / 2);
    }

    private static Set<String> admissionNumbers(Suggestion suggestion) {
        return suggestion.shares().stream()
                .map(Suggestion.Share::admissionNumber)
                .collect(Collectors.toSet());
    }
}
