package com.jeffgicharu.karo.ledger.evaluation;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.ledger.domain.matching.AccountReferences;
import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import com.jeffgicharu.karo.ledger.domain.matching.PaymentClues;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The labelled evaluation set for payment matching: a synthetic school and messy payments, each with the
 * students it is really for (none, when the right answer is to leave it to the bursar). Shared by the rules
 * evaluation and the AI evaluation, so both are measured on exactly the same cases.
 */
final class MatchingEvalSet {

    final List<CandidateStudent> students;
    final List<Case> cases;

    private MatchingEvalSet(List<CandidateStudent> students, List<Case> cases) {
        this.students = students;
        this.cases = cases;
    }

    static MatchingEvalSet load() throws IOException {
        JsonMapper json = JsonMapper.builder().build();
        JsonNode school = json.readTree(resource("matching-eval/school.json"));
        List<CandidateStudent> students = school.get("students")
                .valueStream()
                .map(s -> new CandidateStudent(
                        UUID.nameUUIDFromBytes(
                                s.get("admissionNumber").asString().getBytes(UTF_8)),
                        s.get("admissionNumber").asString(),
                        AccountReferences.normalise(s.get("admissionNumber").asString()),
                        s.get("fullName").asString(),
                        s.get("className").asString(),
                        s.get("balanceMinor").asLong(),
                        s.get("guardians")
                                .valueStream()
                                .map(g -> new CandidateStudent.GuardianClue(
                                        g.get("fullName").asString(),
                                        g.get("phone").asString(),
                                        sha256(g.get("phone").asString())))
                                .toList()))
                .toList();
        List<Case> cases = json.readTree(resource("matching-eval/cases.json"))
                .valueStream()
                .map(c -> new Case(
                        c.get("id").asString(),
                        text(c, "reference"),
                        text(c, "narrative"),
                        text(c, "payerName"),
                        text(c, "payerPhone"),
                        c.get("amountMinor").asLong(),
                        c.get("expected").valueStream().map(JsonNode::asString).collect(Collectors.toUnmodifiableSet()),
                        c.get("note").asString()))
                .toList();
        return new MatchingEvalSet(students, cases);
    }

    record Case(
            String id,
            String reference,
            String narrative,
            String payerName,
            String payerPhone,
            long amountMinor,
            Set<String> expected,
            String note) {

        String payerPhoneHash() {
            return payerPhone == null ? null : sha256(payerPhone);
        }

        PaymentClues clues() {
            return PaymentClues.of(reference, narrative, payerName, payerPhone, payerPhoneHash(), amountMinor);
        }

        /** Right when it names exactly the expected students, or names nobody when nobody is expected. */
        boolean isRight(Set<String> admissionNumbers) {
            return admissionNumbers.equals(expected);
        }
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asString() : null;
    }

    private static InputStream resource(String path) throws IOException {
        InputStream in = MatchingEvalSet.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new IOException("Missing " + path);
        }
        return in;
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
