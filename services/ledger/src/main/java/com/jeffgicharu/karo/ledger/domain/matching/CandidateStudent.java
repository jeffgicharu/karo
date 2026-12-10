package com.jeffgicharu.karo.ledger.domain.matching;

import java.util.List;
import java.util.UUID;

/**
 * A student a payment might be for, with what the rules compare against.
 *
 * @param admissionKey the admission number normalised by {@link AccountReferences#normalise}
 * @param balanceMinor what the student owes now; negative when in credit
 */
public record CandidateStudent(
        UUID studentId,
        String admissionNumber,
        String admissionKey,
        String fullName,
        String className,
        long balanceMinor,
        List<GuardianClue> guardians) {

    public CandidateStudent {
        guardians = List.copyOf(guardians);
    }

    /** @param phone in 2547XXXXXXXX form */
    public record GuardianClue(String fullName, String phone, String phoneHash) {}
}
