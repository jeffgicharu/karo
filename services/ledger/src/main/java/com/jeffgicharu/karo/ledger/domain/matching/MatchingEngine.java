package com.jeffgicharu.karo.ledger.domain.matching;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Scores the students a payment might be for and proposes how to apply it. Pure logic, with no I/O: the
 * candidates are found elsewhere, from the same clues.
 *
 * <p>Each rule contributes {@link Evidence}. A student's confidence combines the evidence as independent
 * probabilities, {@code 1 - (1 - a)(1 - b)...}, so agreeing signals strengthen each other without ever
 * passing 100%. When one guardian's phone paid exactly what their children owe between them, a split
 * across those siblings is also proposed.
 */
public final class MatchingEngine {

    /** Students below this confidence are not worth suggesting. */
    static final double SUGGESTION_FLOOR = 0.3;

    public List<Suggestion> suggest(PaymentClues clues, List<CandidateStudent> candidates) {
        Map<UUID, Scored> scored = new LinkedHashMap<>();
        for (CandidateStudent student : candidates) {
            Set<Evidence> evidence = evidenceFor(clues, student, candidates);
            if (!evidence.isEmpty()) {
                scored.put(student.studentId(), new Scored(student, evidence, combine(evidence)));
            }
        }
        List<Suggestion> suggestions = new ArrayList<>();
        siblingSplit(clues, scored.values()).ifPresent(suggestions::add);
        scored.values().stream()
                .filter(s -> s.confidence() >= SUGGESTION_FLOOR)
                .sorted(Comparator.comparingDouble(Scored::confidence).reversed())
                .limit(5)
                .map(s -> new Suggestion(
                        List.of(new Suggestion.Share(
                                s.student().studentId(),
                                s.student().admissionNumber(),
                                s.student().fullName(),
                                clues.amountMinor())),
                        s.confidence(),
                        describe(s.evidence())))
                .forEach(suggestions::add);
        suggestions.sort(Comparator.comparingDouble(Suggestion::confidence).reversed());
        return List.copyOf(suggestions);
    }

    private static Set<Evidence> evidenceFor(PaymentClues clues, CandidateStudent student, List<CandidateStudent> all) {
        Set<Evidence> evidence = EnumSet.noneOf(Evidence.class);
        String key = student.admissionKey();
        if (!clues.referenceKey().isEmpty() && clues.referenceKey().equals(key)) {
            evidence.add(Evidence.ADMISSION_NUMBER_EXACT);
        } else if (clues.tokens().contains(key) || clues.mentions(key)) {
            evidence.add(Evidence.ADMISSION_NUMBER_IN_TEXT);
        } else if (endingMatches(clues, student, all)) {
            evidence.add(Evidence.ADMISSION_NUMBER_ENDING);
        }

        for (CandidateStudent.GuardianClue guardian : student.guardians()) {
            if (clues.phoneHash() != null && clues.phoneHash().equals(guardian.phoneHash())) {
                evidence.add(Evidence.GUARDIAN_PHONE);
            } else if (clues.maskedPhone() != null && fitsMask(clues.maskedPhone(), guardian.phone())) {
                evidence.add(Evidence.GUARDIAN_PHONE_MASKED);
            }
            if (nameOverlap(clues.payerNameTokens(), guardian.fullName()) >= 2) {
                evidence.add(Evidence.GUARDIAN_NAME);
            }
        }

        int nameParts = nameOverlap(clues.tokens(), student.fullName());
        int studentNameLength = words(student.fullName()).size();
        if (nameParts >= 2 && nameParts == studentNameLength) {
            evidence.add(Evidence.STUDENT_FULL_NAME);
        } else if (nameParts >= 2 || (nameParts == 1 && uniqueFirstName(clues, student, all))) {
            evidence.add(Evidence.STUDENT_NAME_PART);
        }

        if (!evidence.isEmpty()) {
            if (clues.amountMinor() == student.balanceMinor() && student.balanceMinor() > 0) {
                evidence.add(Evidence.AMOUNT_CLEARS_BALANCE);
            }
            if (classMentioned(clues, student)) {
                evidence.add(Evidence.CLASS_MENTIONED);
            }
        }
        return evidence;
    }

    /** "0047" matches MA-2024-0047 only if no other candidate's number ends the same way. */
    private static boolean endingMatches(PaymentClues clues, CandidateStudent student, List<CandidateStudent> all) {
        for (String digits : clues.digitGroups()) {
            String trimmed = digits.replaceFirst("^0+(?=\\d{3})", "");
            if (student.admissionKey().endsWith(digits)
                    || student.admissionKey().endsWith(trimmed)) {
                long sharing = all.stream()
                        .filter(other -> other.admissionKey().endsWith(digits)
                                || other.admissionKey().endsWith(trimmed))
                        .count();
                if (sharing == 1) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean uniqueFirstName(PaymentClues clues, CandidateStudent student, List<CandidateStudent> all) {
        String first = words(student.fullName()).getFirst();
        if (first.length() < 4 || !clues.tokens().contains(first)) {
            return false;
        }
        return all.stream()
                        .filter(other -> words(other.fullName()).getFirst().equals(first))
                        .count()
                == 1;
    }

    private static boolean classMentioned(PaymentClues clues, CandidateStudent student) {
        if (student.className() == null) {
            return false;
        }
        List<String> classWords = words(student.className());
        return classWords.stream()
                        .filter(w -> w.chars().allMatch(Character::isDigit))
                        .anyMatch(clues.tokens()::contains)
                || clues.tokens().containsAll(classWords);
    }

    private static boolean fitsMask(String masked, String phone) {
        if (phone == null || masked.length() != phone.length()) {
            return false;
        }
        for (int i = 0; i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c != '*' && c != phone.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int nameOverlap(Set<String> tokens, String name) {
        return (int) words(name).stream().filter(tokens::contains).count();
    }

    private static List<String> words(String text) {
        if (text == null || text.isBlank()) {
            return List.of("");
        }
        return List.of(text.toUpperCase(Locale.ROOT).trim().split("[^A-Z0-9]+"));
    }

    private static double combine(Set<Evidence> evidence) {
        double doubt = 1.0;
        for (Evidence e : evidence) {
            doubt *= 1.0 - e.weight();
        }
        return Math.round((1.0 - doubt) * 1000) / 1000.0;
    }

    private static List<String> describe(Set<Evidence> evidence) {
        return evidence.stream()
                .sorted(Comparator.comparingDouble(Evidence::weight).reversed())
                .map(Evidence::description)
                .toList();
    }

    /**
     * When the payer is a guardian of several students and paid exactly their combined balance, propose
     * paying each their balance. The phone is strong evidence for the family; the exact sum for the split.
     */
    private static java.util.Optional<Suggestion> siblingSplit(
            PaymentClues clues, java.util.Collection<Scored> scored) {
        List<Scored> family = scored.stream()
                .filter(s -> s.evidence().contains(Evidence.GUARDIAN_PHONE))
                .filter(s -> s.student().balanceMinor() > 0)
                .sorted(Comparator.comparing(s -> s.student().admissionNumber()))
                .toList();
        if (family.size() < 2) {
            return java.util.Optional.empty();
        }
        long owed = family.stream().mapToLong(s -> s.student().balanceMinor()).sum();
        if (owed != clues.amountMinor()) {
            return java.util.Optional.empty();
        }
        List<Suggestion.Share> shares = family.stream()
                .map(s -> new Suggestion.Share(
                        s.student().studentId(),
                        s.student().admissionNumber(),
                        s.student().fullName(),
                        s.student().balanceMinor()))
                .toList();
        String names = family.stream().map(s -> s.student().fullName()).collect(Collectors.joining(" and "));
        return java.util.Optional.of(new Suggestion(
                shares,
                0.85,
                List.of(
                        Evidence.GUARDIAN_PHONE.description(),
                        "The amount is exactly what " + names + " owe between them")));
    }

    private record Scored(CandidateStudent student, Set<Evidence> evidence, double confidence) {}
}
