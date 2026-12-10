package com.jeffgicharu.karo.ledger.domain.matching;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent.GuardianClue;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MatchingEngineTest {

    static final GuardianClue MARY = guardian("Mary Kiprotich", "254700000102");
    static final GuardianClue JAMES = guardian("James Mwangi", "254700000103");

    static final CandidateStudent ACHIENG = student(
            "MA-2023-0142", "Achieng Otieno", "Grade 7 East", 1_850_000, guardian("Grace Otieno", "254700000101"));
    static final CandidateStudent BRIAN = student("MA-2023-0157", "Brian Kiprotich", "Grade 7 East", 750_000, MARY);
    static final CandidateStudent FAITH =
            student("MA-2024-0031", "Faith Wanjiru Mwangi", "Grade 6 West", 2_900_000, JAMES);
    static final CandidateStudent KEVIN = student("MA-2024-0032", "Kevin Mwangi", "Grade 4 North", 2_900_000, JAMES);
    static final CandidateStudent HALIMA =
            student("MA-2022-0219", "Halima Abdi", "Grade 8 East", 2_200_000, guardian("Amina Abdi", "254700000104"));
    static final CandidateStudent NATASHA = student(
            "MA-2024-0047", "Natasha Njeri", "Grade 6 West", 2_600_000, guardian("Peter Njoroge", "254700000107"));

    static final List<CandidateStudent> SCHOOL = List.of(ACHIENG, BRIAN, FAITH, KEVIN, HALIMA, NATASHA);

    final MatchingEngine engine = new MatchingEngine();

    @Test
    void isCertainWhenTheReferenceIsTheAdmissionNumber() {
        var top = engine.suggest(clues("ma 2023 0142", null, null, null, 1_000_000), SCHOOL)
                .getFirst();

        assertThat(top.confidence()).isEqualTo(1.0);
        assertThat(top.shares()).extracting(Suggestion.Share::fullName).containsExactly("Achieng Otieno");
    }

    @Test
    void trustsAGuardiansPhoneMoreWhenTheAmountClearsTheBalance() {
        var top = engine.suggest(clues("fees", null, null, "254700000102", 750_000), SCHOOL)
                .getFirst();

        assertThat(top.shares()).extracting(Suggestion.Share::fullName).containsExactly("Brian Kiprotich");
        assertThat(top.confidence()).isEqualTo(0.86);
        assertThat(top.evidence())
                .containsExactly(Evidence.GUARDIAN_PHONE.description(), Evidence.AMOUNT_CLEARS_BALANCE.description());
    }

    @Test
    void combinesTheEndOfAnAdmissionNumberWithAUniqueFirstName() {
        var top = engine.suggest(clues("219 halima", null, null, null, 1_000_000), SCHOOL)
                .getFirst();

        assertThat(top.shares()).extracting(Suggestion.Share::fullName).containsExactly("Halima Abdi");
        assertThat(top.confidence()).isEqualTo(0.76);
    }

    @Test
    void ignoresAnEndingThatSeveralStudentsShare() {
        // "014" ends nobody's number, "0031" and "0032" are distinct, but "003" would fit both Faith and Kevin.
        var suggestions = engine.suggest(clues("adm 003", null, null, null, 1_000_000), SCHOOL);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void readsANumberHiddenInABankNarrative() {
        var top = engine.suggest(clues(null, "AGENCY DEP NATASHA NJERI ADM 0047", null, null, 1_500_000), SCHOOL)
                .getFirst();

        assertThat(top.shares()).extracting(Suggestion.Share::fullName).containsExactly("Natasha Njeri");
        assertThat(top.confidence()).as("number ending plus full name").isEqualTo(0.9);
    }

    @Test
    void findsAnAdmissionNumberWrittenInFullInABankNarrative() {
        var top = engine.suggest(clues(null, "CHQ DEP FEES MA-2023-0157", "MARY KIPROTICH", null, 500_000), SCHOOL)
                .getFirst();

        assertThat(top.shares()).extracting(Suggestion.Share::fullName).containsExactly("Brian Kiprotich");
        assertThat(top.evidence())
                .containsExactly(Evidence.ADMISSION_NUMBER_IN_TEXT.description(), Evidence.GUARDIAN_NAME.description());
        assertThat(top.confidence())
                .as("number in the narrative plus the depositor's name")
                .isGreaterThan(0.9);
    }

    @Test
    void doesNotReadALongerNumberAsAnAdmissionNumber() {
        var suggestions = engine.suggest(clues(null, "CHQ DEP MA-2023-01579", null, null, 500_000), SCHOOL);

        assertThat(suggestions)
                .flatExtracting(Suggestion::evidence)
                .doesNotContain(Evidence.ADMISSION_NUMBER_IN_TEXT.description());
    }

    @Test
    void proposesSplittingAPaymentThatClearsSiblingsBalancesExactly() {
        var top = engine.suggest(clues("mwangi kids", null, null, "254700000103", 5_800_000), SCHOOL)
                .getFirst();

        assertThat(top.isSplit()).isTrue();
        assertThat(top.shares())
                .extracting(Suggestion.Share::fullName, Suggestion.Share::amountMinor)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Faith Wanjiru Mwangi", 2_900_000L),
                        org.assertj.core.groups.Tuple.tuple("Kevin Mwangi", 2_900_000L));
    }

    @Test
    void givesOnlyWeakCreditToAPartlyHiddenNumber() {
        var top = engine.suggest(clues("fees", null, null, "2547000****4", 500_000), SCHOOL);

        assertThat(top).allSatisfy(s -> assertThat(s.confidence()).isLessThan(0.5));
    }

    @Test
    void suggestsNothingForAReferenceThatSaysNothing() {
        assertThat(engine.suggest(clues("FEES TERM 1", null, null, null, 3_000_000), SCHOOL))
                .isEmpty();
    }

    private static PaymentClues clues(String reference, String narrative, String payerName, String phone, long amount) {
        String hash = phone == null || phone.contains("*") ? null : sha256(phone);
        return PaymentClues.of(reference, narrative, payerName, phone, hash, amount);
    }

    private static CandidateStudent student(
            String admission, String name, String className, long balance, GuardianClue guardian) {
        return new CandidateStudent(
                UUID.randomUUID(),
                admission,
                AccountReferences.normalise(admission),
                name,
                className,
                balance,
                List.of(guardian));
    }

    private static GuardianClue guardian(String name, String phone) {
        return new GuardianClue(name, phone, sha256(phone));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
