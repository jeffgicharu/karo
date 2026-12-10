package com.jeffgicharu.karo.ledger.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ClaudeAnswerCheckTest {

    static final CandidateStudent FAITH =
            student("MA-2024-0031", "Faith Wanjiru Mwangi", "James Mwangi", "254700000103");
    static final CandidateStudent KEVIN = student("MA-2024-0032", "Kevin Mwangi", "James Mwangi", "254700000103");
    static final ClaudeSuggester.Usage USAGE = new ClaudeSuggester.Usage("claude-opus-5-5", 900, 300, 0, 0);
    static final SuggestionPrompt.PaymentFacts PAYMENT =
            new SuggestionPrompt.PaymentFacts("MPESA_C2B", "mwangi kids", null, "JAMES MWANGI", 4_000_000);

    final SuggestionPrompt.Rendered rendered =
            SuggestionPrompt.render(PAYMENT, List.of(FAITH, KEVIN), Set.of(FAITH.studentId()));

    @Test
    void keepsAnAnswerThatNamesRealCandidatesAndFitsThePayment() {
        var answer = new AiAnswer(
                List.of(new AiAnswer.Share("S1", 20_000.00), new AiAnswer.Share("S2", 20_000.00)),
                0.9,
                "The payer is the guardian of both, and the amount splits evenly.");

        var result = ClaudeSuggester.check(answer, rendered, PAYMENT.amountMinor(), USAGE);

        assertThat(result.outcome()).isEqualTo(ClaudeSuggester.Outcome.SUGGESTED);
        assertThat(result.suggestion().orElseThrow().shares())
                .extracting(s -> s.fullName() + "=" + s.amountMinor())
                .containsExactly("Faith Wanjiru Mwangi=2000000", "Kevin Mwangi=2000000");
        assertThat(result.suggestion().orElseThrow().confidence()).isEqualTo(0.9);
    }

    @Test
    void neverTreatsAnAiAnswerAsCertain() {
        var answer = new AiAnswer(List.of(new AiAnswer.Share("S1", 100)), 1.0, "Sure.");

        assertThat(ClaudeSuggester.check(answer, rendered, PAYMENT.amountMinor(), USAGE)
                        .suggestion()
                        .orElseThrow()
                        .confidence())
                .isEqualTo(0.95);
    }

    @Test
    void rejectsInventedCandidatesDuplicatesAndOverpayments() {
        assertThat(check(new AiAnswer.Share("S9", 100))).isEqualTo(ClaudeSuggester.Outcome.INVALID);
        assertThat(check(new AiAnswer.Share("S1", 100), new AiAnswer.Share("S1", 100)))
                .isEqualTo(ClaudeSuggester.Outcome.INVALID);
        assertThat(check(new AiAnswer.Share("S1", 30_000), new AiAnswer.Share("S2", 20_000)))
                .isEqualTo(ClaudeSuggester.Outcome.INVALID);
        assertThat(check(new AiAnswer.Share("S1", 0))).isEqualTo(ClaudeSuggester.Outcome.INVALID);
    }

    @Test
    void treatsAnEmptyAnswerAsNoMatch() {
        assertThat(ClaudeSuggester.check(
                                new AiAnswer(List.of(), 0.1, "Nothing identifies a student."), rendered, 100, USAGE)
                        .outcome())
                .isEqualTo(ClaudeSuggester.Outcome.NO_MATCH);
    }

    @Test
    void sendsNoPhoneNumbersOnlyWhetherThePayerIsAGuardian() {
        assertThat(rendered.text())
                .doesNotContain("2547")
                .doesNotContain("0700")
                .contains("S1 | MA-2024-0031 | Faith Wanjiru Mwangi")
                .contains("the payer's phone is a guardian's")
                .contains("Reference typed by the payer: \"mwangi kids\"");
    }

    @Test
    void pricesCallsFromTheirTokenUsage() {
        var usage = new ClaudeSuggester.Usage("claude-opus-5-5", 1_000_000, 100_000, 0, 0);

        assertThat(usage.costUsd(new AiProperties.Pricing(null, null, null, null)))
                .isEqualByComparingTo("6.000000");
    }

    private ClaudeSuggester.Outcome check(AiAnswer.Share... shares) {
        return ClaudeSuggester.check(new AiAnswer(List.of(shares), 0.7, "x"), rendered, PAYMENT.amountMinor(), USAGE)
                .outcome();
    }

    private static CandidateStudent student(String admission, String name, String guardian, String phone) {
        return new CandidateStudent(
                UUID.randomUUID(),
                admission,
                admission.replace("-", ""),
                name,
                "Grade 6",
                2_000_000,
                List.of(new CandidateStudent.GuardianClue(guardian, phone, "hash-" + phone)));
    }
}
