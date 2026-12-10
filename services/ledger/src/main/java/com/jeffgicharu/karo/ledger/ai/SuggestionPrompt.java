package com.jeffgicharu.karo.ledger.ai;

import com.jeffgicharu.karo.ledger.domain.matching.CandidateStudent;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Claude sees. The stable instructions come first and are cached; the payment and its candidates follow.
 * Candidates are referred to by code, and phone numbers never leave Karo: the model is told only whether the
 * payer's number belongs to a guardian.
 */
public final class SuggestionPrompt {

    static final String SYSTEM = """
            You help a Kenyan school's bursar decide which student a school-fee payment is for. Parents pay by \
            M-Pesa or bank deposit and type whatever they like as the reference: an admission number with typos \
            or only its last digits, a child's first name, a sibling's name, a class, "fees", or nothing useful.

            You get one payment and a list of candidate students at the school, each with a code (S1, S2...), \
            their admission number, class, what they still owe, their guardians' names, and whether the payer's \
            phone number is registered to one of their guardians.

            Decide which student or students the payment is most likely for.
            - Weigh evidence in this order: an admission number or a distinctive part of one; the payer's phone \
            belonging to a guardian; the student's name; the payer's name matching a guardian; an amount equal \
            to what a student owes; the class.
            - If the evidence points to a family and the amount covers more than one child, you may split it. \
            Shares must add up to no more than the payment. Give each child no more than they owe unless the \
            reference clearly says otherwise.
            - If nothing points to a particular student, return no shares. A wrong guess costs the school more \
            than no guess: the bursar makes the final decision either way.
            - Use only codes from the list.
            - confidence is your probability, from 0 to 1, that the shares are right.
            - explanation is one or two plain sentences naming the evidence you used, written for the bursar.
            """;

    private SuggestionPrompt() {}

    /**
     * @param payerPhoneMatches the codes of candidates whose guardian's phone the payment came from
     */
    static Rendered render(
            PaymentFacts payment, List<CandidateStudent> candidates, java.util.Set<java.util.UUID> payerPhoneMatches) {
        Map<String, CandidateStudent> codes = new LinkedHashMap<>();
        StringBuilder text = new StringBuilder();
        text.append("Payment\n");
        text.append("- Amount: KES ").append(shillings(payment.amountMinor())).append('\n');
        text.append("- Channel: ").append(payment.channel()).append('\n');
        text.append("- Reference typed by the payer: ")
                .append(quoted(payment.accountReference()))
                .append('\n');
        if (payment.narrative() != null && !payment.narrative().isBlank()) {
            text.append("- Bank narrative: ")
                    .append(quoted(payment.narrative()))
                    .append('\n');
        }
        text.append("- Payer's name: ").append(quoted(payment.payerName())).append('\n');
        text.append("\nCandidates\n");
        int n = 1;
        for (CandidateStudent student : candidates) {
            String code = "S" + n++;
            codes.put(code, student);
            text.append(code)
                    .append(" | ")
                    .append(student.admissionNumber())
                    .append(" | ")
                    .append(student.fullName())
                    .append(" | ")
                    .append(student.className() == null ? "no class" : student.className())
                    .append(" | owes KES ")
                    .append(shillings(Math.max(0, student.balanceMinor())))
                    .append(" | guardians: ")
                    .append(
                            student.guardians().isEmpty()
                                    ? "none recorded"
                                    : String.join(
                                            ", ",
                                            student.guardians().stream()
                                                    .map(CandidateStudent.GuardianClue::fullName)
                                                    .toList()))
                    .append(
                            payerPhoneMatches.contains(student.studentId())
                                    ? " | the payer's phone is a guardian's"
                                    : "")
                    .append('\n');
        }
        return new Rendered(text.toString(), Map.copyOf(codes));
    }

    private static String shillings(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString();
    }

    private static String quoted(String value) {
        return value == null || value.isBlank() ? "(none)" : "\"" + value.strip() + "\"";
    }

    /** The user message and which student each code stands for. */
    record Rendered(String text, Map<String, CandidateStudent> codes) {}

    /** The parts of a payment the model needs; nothing else is sent. */
    public record PaymentFacts(
            String channel, String accountReference, String narrative, String payerName, long amountMinor) {}
}
