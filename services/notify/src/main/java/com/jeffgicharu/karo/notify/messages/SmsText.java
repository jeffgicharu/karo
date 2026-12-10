package com.jeffgicharu.karo.notify.messages;

/**
 * How many text messages a body takes. Plain text in the GSM 7-bit alphabet fits 160 characters in one
 * message and 153 per part when longer; one character outside it (a curly quote, an emoji) switches the whole
 * body to UCS-2, which fits 70, or 67 per part. Providers charge per part.
 */
public final class SmsText {

    private static final String BASIC = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?"
            + "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà";

    /** Characters that cost two places: an escape and the character. */
    private static final String EXTENDED = "^{}\\[~]|€\f";

    private SmsText() {}

    public static boolean isGsm(String body) {
        return body.codePoints().allMatch(c -> BASIC.indexOf(c) >= 0 || EXTENDED.indexOf(c) >= 0);
    }

    public static int segments(String body) {
        if (isGsm(body)) {
            int length =
                    body.codePoints().map(c -> EXTENDED.indexOf(c) >= 0 ? 2 : 1).sum();
            return length <= 160 ? 1 : (length + 152) / 153;
        }
        int units = body.length();
        return units <= 70 ? 1 : (units + 66) / 67;
    }
}
