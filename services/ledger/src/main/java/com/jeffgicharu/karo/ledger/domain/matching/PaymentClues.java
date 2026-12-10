package com.jeffgicharu.karo.ledger.domain.matching;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a payment says about who it is for, extracted from the payer's reference, the bank narrative and the
 * payer's name and phone. Everything is normalised once here so the rules compare like with like.
 *
 * @param referenceKey the whole reference normalised as an admission number would be
 * @param tokens words and numbers of three or more characters from the reference, narrative and payer name,
 *     upper-cased
 * @param digitGroups runs of three or more digits, which are often the significant part of an admission
 *     number ("0047" in "MA-2024-0047")
 * @param phoneHash SHA-256 of the payer's number in 2547XXXXXXXX form, when known
 * @param maskedPhone the payer's number with hidden digits as {@code *}, when that is all Safaricom revealed
 * @param compactText the reference and narrative with everything but letters and digits removed, so that an
 *     admission number written with dashes or spaces ("MA-2024-0047", "MA 2024 0047") can still be found
 */
public record PaymentClues(
        String referenceKey,
        Set<String> tokens,
        Set<String> digitGroups,
        Set<String> payerNameTokens,
        String phoneHash,
        String maskedPhone,
        long amountMinor,
        String compactText) {

    /**
     * Whether an admission number, normalised as {@link AccountReferences#normalise} does, is written in the
     * reference or narrative, however it was punctuated. It must stand on its own: MA-2024-0047 is not in
     * "MA-2024-00471", and a number of fewer than six characters is only trusted as a word of its own.
     */
    public boolean mentions(String admissionKey) {
        if (admissionKey.length() < 6) {
            return false;
        }
        for (int at = compactText.indexOf(admissionKey); at >= 0; at = compactText.indexOf(admissionKey, at + 1)) {
            int end = at + admissionKey.length();
            boolean digitBefore = at > 0
                    && Character.isDigit(compactText.charAt(at - 1))
                    && Character.isDigit(admissionKey.charAt(0));
            boolean digitAfter = end < compactText.length()
                    && Character.isDigit(compactText.charAt(end))
                    && Character.isDigit(admissionKey.charAt(admissionKey.length() - 1));
            if (!digitBefore && !digitAfter) {
                return true;
            }
        }
        return false;
    }

    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9]{3,}");
    private static final Pattern DIGITS = Pattern.compile("\\d{3,}");
    private static final Set<String> NOISE = Set.of(
            "FEES",
            "FEE",
            "SCHOOL",
            "TERM",
            "PAYMENT",
            "DEP",
            "DEPOSIT",
            "CASH",
            "CHQ",
            "CHEQUE",
            "EFT",
            "FROM",
            "FOR",
            "AND",
            "THE",
            "ADM",
            "ADMN",
            "GRADE",
            "FORM",
            "CLASS",
            "BALANCE",
            "MPESA",
            "PAYBILL",
            "AGENCY",
            "TRANSFER",
            "KES",
            "KSH",
            "STD",
            "NUMBER",
            "NO",
            "STUDENT");

    public static PaymentClues of(
            String accountReference,
            String narrative,
            String payerName,
            String payerPhone,
            String payerPhoneHash,
            long amountMinor) {
        String text = (nullToEmpty(accountReference) + " " + nullToEmpty(narrative)).toUpperCase(Locale.ROOT);
        Set<String> tokens = new LinkedHashSet<>(words(text));
        Set<String> nameTokens =
                new LinkedHashSet<>(words(nullToEmpty(payerName).toUpperCase(Locale.ROOT)));
        Set<String> digits = new LinkedHashSet<>();
        Matcher digitMatch = DIGITS.matcher(text);
        while (digitMatch.find()) {
            String group = digitMatch.group();
            if (!group.startsWith("254") && !(group.length() == 10 && group.startsWith("07"))) {
                digits.add(group);
            }
        }
        String masked = payerPhone != null && payerPhone.contains("*") ? payerPhone : null;
        return new PaymentClues(
                AccountReferences.normalise(accountReference),
                Set.copyOf(tokens),
                Set.copyOf(digits),
                Set.copyOf(nameTokens),
                payerPhoneHash,
                masked,
                amountMinor,
                AccountReferences.normalise(text));
    }

    private static List<String> words(String text) {
        List<String> words = new java.util.ArrayList<>();
        Matcher match = WORD.matcher(text);
        while (match.find()) {
            String word = match.group();
            if (!NOISE.contains(word)) {
                words.add(word);
            }
        }
        return words;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
