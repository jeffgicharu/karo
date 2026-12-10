package com.jeffgicharu.karo.intake.domain;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * The payer's phone number as far as the provider reveals it. Safaricom sends C2B confirmations with the
 * number in one of three forms, depending on the account's settings and the API version: in full, partly
 * masked ({@code 25470****149}), or as a SHA-256 hash of the full number. Matching works on whatever is
 * available, so all three are kept:
 *
 * <ul>
 *   <li>{@code number}: the full number in {@code 2547XXXXXXXX} form, or the masked form, or null
 *   <li>{@code sha256}: the hash of the full number, computed here when the number is known
 * </ul>
 */
public record PayerPhone(String number, String sha256) {

    private static final Pattern KENYAN_MOBILE = Pattern.compile("^(?:\\+?254|0)?([17]\\d{8})$");
    private static final Pattern MASKED = Pattern.compile("^[0-9*]{9,13}$");
    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-fA-F]{64}$");

    public static final PayerPhone UNKNOWN = new PayerPhone(null, null);

    /** Interprets whatever the provider sent: full, masked, hashed or blank. */
    public static PayerPhone parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        String value = raw.replaceAll("[\\s-]", "");
        if (SHA256_HEX.matcher(value).matches()) {
            return new PayerPhone(null, value.toLowerCase());
        }
        var mobile = KENYAN_MOBILE.matcher(value);
        if (mobile.matches()) {
            String normalised = "254" + mobile.group(1);
            return new PayerPhone(normalised, hash(normalised));
        }
        if (value.contains("*") && MASKED.matcher(value).matches()) {
            return new PayerPhone(value, null);
        }
        return UNKNOWN;
    }

    /** SHA-256 of a number in {@code 2547XXXXXXXX} form, as hex: the form Safaricom uses for hashed MSISDNs. */
    public static String hash(String normalisedNumber) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalisedNumber.getBytes(UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
