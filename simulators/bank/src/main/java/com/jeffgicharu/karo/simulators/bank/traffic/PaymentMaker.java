package com.jeffgicharu.karo.simulators.bank.traffic;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.demo.DemoFamilies;
import com.jeffgicharu.karo.demo.DemoPupil;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Decides who pays and how much, the way the demo's families would: only families who still owe, the more owed
 * the likelier, mostly in instalments, sometimes clearing the balance exactly, rarely paying a little over.
 * References are written as parents write them, and payer numbers are hashed, as Daraja's version 2 sends them.
 */
class PaymentMaker {

    /** Nobody pays less than this, unless it is what clears their balance. */
    static final long SMALLEST = 50_000;

    private static final DateTimeFormatter TRANS_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789";

    private final List<DemoPupil> families = DemoFamilies.pupils();
    private final RandomGenerator random;
    private final Clock clock;
    private final ZoneId zone;
    private final String paybill;
    private final double strangerShare;

    PaymentMaker(RandomGenerator random, Clock clock, ZoneId zone, String paybill, double strangerShare) {
        this.random = random;
        this.clock = clock;
        this.zone = zone;
        this.paybill = paybill;
        this.strangerShare = strangerShare;
    }

    /** A family who still owes, picked with odds in proportion to what they owe; empty if nobody owes. */
    Optional<DemoPupil> pick(Map<String, Long> balances) {
        long total = 0;
        for (DemoPupil pupil : families) {
            total += Math.max(balances.getOrDefault(pupil.admission(), 0L), 0);
        }
        if (total <= 0) {
            return Optional.empty();
        }
        long point = random.nextLong(total);
        for (DemoPupil pupil : families) {
            point -= Math.max(balances.getOrDefault(pupil.admission(), 0L), 0);
            if (point < 0) {
                return Optional.of(pupil);
            }
        }
        return Optional.empty();
    }

    /** What a family pays towards a balance: an instalment, the balance exactly, or rarely a little over. */
    long amount(long balance) {
        if (balance <= SMALLEST) {
            return balance;
        }
        double roll = random.nextDouble();
        if (roll < 0.68) {
            long instalment = hundreds(balance * (25 + random.nextInt(36)) / 100);
            return Math.clamp(instalment, SMALLEST, balance);
        }
        if (roll < 0.96) {
            return balance;
        }
        return balance + (5 + random.nextInt(16)) * 10_000L;
    }

    /** Someone who is not a parent, paying the paybill by mistake. */
    boolean stranger() {
        return random.nextDouble() < strangerShare;
    }

    C2bNotification fromStranger() {
        long amount = (20 + random.nextInt(81)) * 10_000L;
        return notification(
                random.nextBoolean() ? "FEES" : "school fees",
                amount,
                "254" + (711_000_000 + random.nextInt(9_000_000)),
                "SAMWEL",
                "KIPCHUMBA");
    }

    /** A payment by a child's guardian, from their phone. */
    C2bNotification forFamily(DemoPupil pupil, long amountMinor) {
        String[] names = pupil.guardian().toUpperCase(Locale.ROOT).split(" ", 2);
        return notification(
                reference(pupil), amountMinor, pupil.internationalPhone(), names[0], names.length > 1 ? names[1] : "");
    }

    private String reference(DemoPupil pupil) {
        int roll = random.nextInt(100);
        if (roll < 76) return pupil.admission();
        if (roll < 86)
            return pupil.admission()
                    .toLowerCase(Locale.ROOT)
                    .replaceFirst("-", "")
                    .replace("-", " ");
        if (roll < 94) return pupil.firstName().toLowerCase(Locale.ROOT) + " fees";
        return random.nextBoolean() ? "fees" : "school fees";
    }

    /** Amounts in whole hundreds of shillings, as people type them. */
    private static long hundreds(long minor) {
        return Math.round(minor / 10_000.0) * 10_000;
    }

    private C2bNotification notification(String reference, long amountMinor, String phone, String first, String last) {
        var id = new StringBuilder("U");
        for (int i = 0; i < 9; i++) {
            id.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return new C2bNotification(
                "Pay Bill",
                id.toString(),
                TRANS_TIME.format(clock.instant().atZone(zone)),
                BigDecimal.valueOf(amountMinor, 2).toPlainString(),
                paybill,
                reference,
                "",
                "",
                "",
                sha256(phone),
                first,
                "",
                last);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
