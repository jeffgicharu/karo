package com.jeffgicharu.karo.ledger.receipts;

/** Writes an amount the way a Kenyan receipt does: "Fifteen thousand shillings and fifty cents only". */
final class AmountInWords {

    private static final String[] ONES = {
        "zero",
        "one",
        "two",
        "three",
        "four",
        "five",
        "six",
        "seven",
        "eight",
        "nine",
        "ten",
        "eleven",
        "twelve",
        "thirteen",
        "fourteen",
        "fifteen",
        "sixteen",
        "seventeen",
        "eighteen",
        "nineteen"
    };
    private static final String[] TENS = {
        "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
    };
    private static final String[] SCALES = {"", " thousand", " million", " billion"};

    private AmountInWords() {}

    static String shillings(long minor) {
        long shillings = minor / 100;
        long cents = minor % 100;
        String words = words(shillings) + (shillings == 1 ? " shilling" : " shillings");
        if (cents > 0) {
            words += " and " + words(cents) + (cents == 1 ? " cent" : " cents");
        }
        return Character.toUpperCase(words.charAt(0)) + words.substring(1) + " only";
    }

    /**
     * British style: groups joined by commas, and a last group under a hundred joined by "and". 1,015 is "one
     * thousand and fifteen"; 26,500 is "twenty-six thousand, five hundred".
     */
    static String words(long number) {
        if (number == 0) {
            return ONES[0];
        }
        java.util.List<String> groups = new java.util.ArrayList<>();
        int lowest = (int) (number % 1000);
        for (int scale = 0; number > 0; scale++, number /= 1000) {
            int group = (int) (number % 1000);
            if (group > 0) {
                groups.addFirst(hundreds(group) + SCALES[scale]);
            }
        }
        if (groups.size() > 1 && lowest > 0 && lowest < 100) {
            String last = groups.removeLast();
            return String.join(", ", groups) + " and " + last;
        }
        return String.join(", ", groups);
    }

    private static String hundreds(int number) {
        StringBuilder out = new StringBuilder();
        if (number >= 100) {
            out.append(ONES[number / 100]).append(" hundred");
            number %= 100;
            if (number > 0) {
                out.append(" and ");
            }
        }
        if (number >= 20) {
            out.append(TENS[number / 10]);
            if (number % 10 > 0) {
                out.append("-").append(ONES[number % 10]);
            }
        } else if (number > 0) {
            out.append(ONES[number]);
        }
        return out.toString();
    }
}
