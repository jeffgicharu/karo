package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.PaymentClues;
import java.util.List;
import java.util.UUID;

/** Finds the students a payment's clues could point to, within one school. */
public interface MatchCandidates {

    List<CandidateStudent> candidatesFor(UUID schoolId, PaymentClues clues);

    /** A school's active students, in admission-number order, up to the limit. */
    List<CandidateStudent> everyStudent(UUID schoolId, int limit);
}
