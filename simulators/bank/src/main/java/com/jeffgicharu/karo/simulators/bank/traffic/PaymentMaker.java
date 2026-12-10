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
import java.util.random.RandomGenerator;

/**
 * Writes the payments families make: mostly the right admission number, sometimes a name or "fees", now and
 * then a stranger. Payer numbers are hashed, as Daraja's version 2 sends them.
 */
class PaymentMaker {

    private static final DateTimeFormatter TRANS_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789";

    private final List<DemoPupil> families = DemoFamilies.pupils();
    private final RandomGenerator random;
    private final Clock clock;
    private final ZoneId zone;
    private final String paybill;

    PaymentMaker(RandomGenerator random, Clock clock, ZoneId zone, String paybill) {
        this.random = random;
        this.clock = clock;
        this.zone = zone;
        this.paybill = paybill;
    }

    /** A payment by a random family, or occasionally by someone who is not a parent. */
    C2bNotification next() {
        if (random.nextInt(100) < 3) {
            return notification(
                    "FEES", amount(), "254" + (711_000_000 + random.nextInt(9_000_000)), "SAMWEL", "KIPCHUMBA");
        }
        DemoPupil pupil = families.get(random.nextInt(families.size()));
        return forFamily(pupil, reference(pupil), amount());
    }

    /** A payment by a child's guardian, from their phone. */
    C2bNotification forFamily(DemoPupil pupil, String reference, long amountMinor) {
        String[] names = pupil.guardian().toUpperCase(Locale.ROOT).split(" ", 2);
        return notification(
                reference, amountMinor, pupil.internationalPhone(), names[0], names.length > 1 ? names[1] : "");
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

    /** Instalments of KES 2,000 to 20,000, in whole hundreds as people type them. */
    private long amount() {
        return (20 + random.nextInt(181)) * 10_000L;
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
