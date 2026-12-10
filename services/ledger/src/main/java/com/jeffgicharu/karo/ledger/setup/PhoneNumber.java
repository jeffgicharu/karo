package com.jeffgicharu.karo.ledger.setup;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * A Kenyan mobile number in {@code 2547XXXXXXXX} or {@code 2541XXXXXXXX} form, with the SHA-256 Safaricom
 * uses when it hides the payer's number. Accepts the ways people write numbers: 0712 345 678, +254712345678,
 * 712-345-678.
 */
public record PhoneNumber(String value, String sha256) {

    private static final Pattern KENYAN_MOBILE = Pattern.compile("^(?:\\+?254|0)?([17]\\d{8})$");

    public static PhoneNumber parse(String raw) {
        if (raw == null) {
            throw new SetupRuleException("A phone number is required");
        }
        var match = KENYAN_MOBILE.matcher(raw.replaceAll("[\\s().-]", ""));
        if (!match.matches()) {
            throw new SetupRuleException("Not a Kenyan mobile number: " + raw);
        }
        String value = "254" + match.group(1);
        return new PhoneNumber(value, hash(value));
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
