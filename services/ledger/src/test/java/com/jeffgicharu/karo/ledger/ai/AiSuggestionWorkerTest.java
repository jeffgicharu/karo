package com.jeffgicharu.karo.ledger.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import com.jeffgicharu.karo.ledger.review.PaymentSuggestions;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(
        properties = {
            "karo.messaging.outbox.relay-enabled=false",
            "karo.ai.enabled=true",
            "karo.ai.api-key=test-key-not-used",
            "karo.ai.poll-interval=1h",
            "karo.ai.max-calls-per-hour=1000"
        })
@Import({KaroContainers.class, TestTokens.Trust.class, AiSuggestionWorkerTest.FakeClaude.class})
class AiSuggestionWorkerTest {

    /** Stands in for Claude: always proposes the first candidate, at a known token cost. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FakeClaude {
        @Bean
        @Primary
        PaymentSuggester fakeSuggester() {
            return (payment, candidates, phoneMatches) -> {
                var first = candidates.getFirst();
                var share = new Suggestion.Share(
                        first.studentId(), first.admissionNumber(), first.fullName(), payment.amountMinor());
                return new ClaudeSuggester.Result(
                        ClaudeSuggester.Outcome.SUGGESTED,
                        Optional.of(
                                new Suggestion(List.of(share), 0.7, List.of("The payer's name matches a guardian"))),
                        new ClaudeSuggester.Usage("claude-opus-5-5", 1000, 400, 0, 0));
            };
        }
    }

    @Autowired
    AiSuggestionWorker worker;

    @Autowired
    PaymentReception reception;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    PaymentSuggestions suggestions;

    @Autowired
    JdbcClient jdbc;

    UUID school;
    String paybill;

    @BeforeEach
    void school() {
        jdbc.sql("delete from ai_call").update();
        school = onboarding.createSchool("Mwangaza Academy", "ai-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        "MA-1",
                        "Wycliffe Ouma",
                        "Grade 7",
                        null,
                        List.of(new StudentDirectory.GuardianDetails("Rose Ouma", "0700000106", "Mother")),
                        List.of()));
    }

    @Test
    void asksOnceAboutAPaymentTheRulesCouldNotPlaceAndPricesTheCall() {
        UUID payment = pay("PAYMENT FOR MY SON");

        worker.runOnce();
        worker.runOnce();

        assertThat(callsFor(payment)).as("one call, however many passes").isEqualTo(1);
        assertThat(aiSuggestions(payment))
                .singleElement()
                .satisfies(s -> assertThat(s.shares().getFirst().fullName()).isEqualTo("Wycliffe Ouma"));
        // 1,000 input tokens at US$4 per million, plus 400 output tokens at US$20 per million.
        assertThat(jdbc.sql("select cost_usd from ai_call where payment_id = :p")
                        .param("p", payment)
                        .query(BigDecimal.class)
                        .single())
                .isEqualByComparingTo("0.012");
    }

    @Test
    void reusesAnEarlierAnswerForAnIdenticalPaymentForFree() {
        pay("SAME TEXT EVERY TERM");
        worker.runOnce();

        UUID repeat = pay("SAME TEXT EVERY TERM");
        worker.runOnce();

        assertThat(aiSuggestions(repeat)).hasSize(1);
        assertThat(jdbc.sql("select outcome from ai_call where payment_id = :p")
                        .param("p", repeat)
                        .query(String.class)
                        .single())
                .isEqualTo("REUSED");
    }

    @Test
    void stopsForTheRestOfTheMonthOnceTheBudgetIsSpent() {
        UUID earlier = pay("EARLIER");
        jdbc.sql("""
                        insert into ai_call (id, school_id, payment_id, fingerprint, outcome, cost_usd)
                        values (gen_random_uuid(), :s, :p, 'x', 'SUGGESTED', 4.00)
                        """).param("s", school).param("p", earlier).update();
        UUID payment = pay("PAYMENT FOR MY DAUGHTER");

        worker.runOnce();

        assertThat(aiSuggestions(payment)).isEmpty();
        assertThat(callsFor(payment)).isZero();
        assertThat(worker.health(true).getDetails()).containsEntry("state", "BUDGET_USED");
    }

    private long callsFor(UUID payment) {
        return jdbc.sql("select count(*) from ai_call where payment_id = :p")
                .param("p", payment)
                .query(Long.class)
                .single();
    }

    private List<PaymentSuggestions.StoredSuggestion> aiSuggestions(UUID payment) {
        return suggestions.active(school, payment).stream()
                .filter(s -> s.source() == PaymentSuggestions.Source.AI)
                .toList();
    }

    private UUID pay(String reference) {
        UUID id = UUID.randomUUID();
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        id,
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "Q" + UUID.randomUUID().toString().substring(0, 9),
                        reference,
                        1_000_000,
                        "KES",
                        Instant.now(),
                        "ROSE OUMA",
                        null,
                        null,
                        null));
        return id;
    }
}
