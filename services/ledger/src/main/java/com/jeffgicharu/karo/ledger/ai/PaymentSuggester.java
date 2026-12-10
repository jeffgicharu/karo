package com.jeffgicharu.karo.ledger.ai;

import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Proposes who a payment is for when the matching rules could not tell. */
public interface PaymentSuggester {

    ClaudeSuggester.Result suggest(
            SuggestionPrompt.PaymentFacts payment, List<CandidateStudent> candidates, Set<UUID> payerPhoneMatches);
}
