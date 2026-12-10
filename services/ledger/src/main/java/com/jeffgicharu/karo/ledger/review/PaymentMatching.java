package com.jeffgicharu.karo.ledger.review;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.MatchCandidates;
import com.jeffgicharu.karo.ledger.application.PaymentAllocator;
import com.jeffgicharu.karo.ledger.domain.matching.MatchingEngine;
import com.jeffgicharu.karo.ledger.domain.matching.PaymentClues;
import com.jeffgicharu.karo.ledger.domain.matching.Suggestion;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides what happens to a newly received payment: applied automatically when the rules are sure, or left
 * for the bursar with ranked suggestions when they are not.
 *
 * <p>Automatic application needs a single student, confidence of at least 0.9 (configurable), and a clear
 * lead over the next suggestion, or the student's exact admission number with no other student matching
 * theirs. Splits between siblings are always left for a person to approve.
 */
@Service
public class PaymentMatching {

    static final String MATCHER = "system:matching";

    private final MatchCandidates candidates;
    private final PaymentAllocator allocator;
    private final PaymentSuggestions suggestions;
    private final MatchingProperties properties;
    private final MatchingEngine engine = new MatchingEngine();

    public PaymentMatching(
            MatchCandidates candidates,
            PaymentAllocator allocator,
            PaymentSuggestions suggestions,
            MatchingProperties properties) {
        this.candidates = candidates;
        this.allocator = allocator;
        this.suggestions = suggestions;
        this.properties = properties;
    }

    /** @return whether the payment was applied automatically */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean match(UUID schoolId, PaymentReceived payment) {
        PaymentClues clues = PaymentClues.of(
                payment.accountReference(),
                payment.narrative(),
                payment.payerName(),
                payment.payerPhone(),
                payment.payerPhoneHash(),
                payment.amountMinor());
        List<Suggestion> ranked = engine.suggest(clues, candidates.candidatesFor(schoolId, clues));
        if (ranked.isEmpty()) {
            return false;
        }
        Suggestion best = ranked.getFirst();
        double runnerUp = ranked.size() > 1 ? ranked.get(1).confidence() : 0;
        // An exact admission number (confidence 1.0) names the student outright: a sibling who shares the
        // payer's phone scores highly too, but cannot outweigh it unless their own admission number also matched.
        boolean named = best.confidence() >= 1.0 && runnerUp < 1.0;
        boolean certain = !best.isSplit()
                && best.confidence() >= properties.autoApplyConfidence()
                && (named || best.confidence() - runnerUp >= properties.autoApplyMargin());
        if (!certain) {
            suggestions.save(schoolId, payment.paymentId(), PaymentSuggestions.Source.RULES, ranked);
            return false;
        }
        var share = best.shares().getFirst();
        allocator.allocate(new PaymentAllocator.AllocationRequest(
                schoolId,
                payment.paymentId(),
                share.studentId(),
                payment.amountMinor(),
                best.confidence() >= 1.0 ? AllocationMethod.EXACT_REFERENCE : AllocationMethod.RULE,
                BigDecimal.valueOf(best.confidence()).setScale(3, RoundingMode.HALF_UP),
                String.join("; ", best.evidence()),
                MATCHER));
        return true;
    }
}
