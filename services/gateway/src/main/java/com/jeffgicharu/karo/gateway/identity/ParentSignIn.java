package com.jeffgicharu.karo.gateway.identity;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.jeffgicharu.karo.gateway.security.InternalTokens;
import com.jeffgicharu.karo.security.Role;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Parents sign in with their phone number and a six-digit code sent by SMS. A code is sent only if the
 * number belongs to a guardian, but the answer to the request is the same either way, so the endpoint
 * cannot be used to discover whose number is registered.
 *
 * <p>Codes live in Redis for five minutes, as a hash. Each number gets at most five guesses per code and
 * three codes per quarter-hour; each client address gets at most ten codes per quarter-hour.
 */
@Service
public class ParentSignIn {

    static final Duration CODE_LIFETIME = Duration.ofMinutes(5);
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_GUESSES = 5;
    static final int MAX_CODES_PER_PHONE = 3;
    static final int MAX_CODES_PER_ADDRESS = 10;

    private static final Logger log = LoggerFactory.getLogger(ParentSignIn.class);
    private static final Pattern KENYAN_MOBILE = Pattern.compile("^(?:\\+?254|0)?([17]\\d{8})$");

    private final StringRedisTemplate redis;
    private final RestClient http;
    private final InternalTokens tokens;
    private final URI ledger;
    private final URI notify;
    private final SecureRandom random = new SecureRandom();

    public ParentSignIn(
            StringRedisTemplate redis,
            RestClient.Builder http,
            InternalTokens tokens,
            @Value("${karo.services.ledger}") URI ledger,
            @Value("${karo.services.notify}") URI notify) {
        this.redis = redis;
        this.http = http.build();
        this.tokens = tokens;
        this.ledger = ledger;
        this.notify = notify;
    }

    /** Normalises what a parent typed to 2547XXXXXXXX, or empty if it is not a Kenyan mobile number. */
    public static Optional<String> normalise(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        var match = KENYAN_MOBILE.matcher(typed.replaceAll("[\\s().-]", ""));
        return match.matches() ? Optional.of("254" + match.group(1)) : Optional.empty();
    }

    /**
     * Sends a code if the number belongs to a guardian.
     *
     * @return the code itself when {@code revealCode} is set and a code was sent (the public demo, whose SMS
     *     only reach a sandbox); otherwise empty
     */
    public CodeRequest requestCode(String phone, String address, boolean revealCode) {
        if (count("otp:requests:phone:" + phone) >= MAX_CODES_PER_PHONE
                || count("otp:requests:address:" + address) >= MAX_CODES_PER_ADDRESS) {
            return CodeRequest.THROTTLED;
        }
        increment("otp:requests:phone:" + phone, WINDOW);
        increment("otp:requests:address:" + address, WINDOW);

        Optional<String> guardian = guardianName(phone);
        if (guardian.isEmpty()) {
            log.info("Sign-in code requested for a number that belongs to no guardian");
            return CodeRequest.ACCEPTED;
        }
        String code = "%06d".formatted(random.nextInt(1_000_000));
        redis.opsForValue().set(codeKey(phone), hash(phone, code), CODE_LIFETIME);
        redis.opsForValue().set(nameKey(phone), guardian.get(), CODE_LIFETIME);
        redis.delete(guessesKey(phone));
        sendSms(phone, "Karo: your sign-in code is " + code + ". It expires in 5 minutes. Never share it.");
        return revealCode ? CodeRequest.revealed(code) : CodeRequest.ACCEPTED;
    }

    /** Checks a code. A correct code works once. */
    public Optional<KaroUser> verify(String phone, String code) {
        String expected = redis.opsForValue().get(codeKey(phone));
        if (expected == null) {
            return Optional.empty();
        }
        Long guesses = redis.opsForValue().increment(guessesKey(phone));
        if (guesses != null && guesses == 1) {
            redis.expire(guessesKey(phone), CODE_LIFETIME);
        }
        if (guesses != null && guesses > MAX_GUESSES) {
            redis.delete(codeKey(phone));
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(expected.getBytes(UTF_8), hash(phone, code).getBytes(UTF_8))) {
            return Optional.empty();
        }
        String name =
                Optional.ofNullable(redis.opsForValue().get(nameKey(phone))).orElse("Parent");
        redis.delete(java.util.List.of(codeKey(phone), nameKey(phone), guessesKey(phone)));
        return Optional.of(parent(phone, name));
    }

    /** The account a parent signs in to: stable for a phone number, so their actions are attributable. */
    public static KaroUser parent(String phone, String name) {
        UUID id = UUID.nameUUIDFromBytes(("parent:" + phone).getBytes(UTF_8));
        return new KaroUser(id, name, Role.PARENT, null, null, phone);
    }

    private Optional<String> guardianName(String phone) {
        try {
            Map<?, ?> lookup = http.get()
                    .uri(ledger.resolve("/internal/guardians?phone=" + phone))
                    .header("Authorization", "Bearer " + tokens.mintForService())
                    .retrieve()
                    .body(Map.class);
            if (lookup != null && Boolean.TRUE.equals(lookup.get("exists"))) {
                return Optional.of(String.valueOf(lookup.get("name")));
            }
            return Optional.empty();
        } catch (RestClientException e) {
            throw new SignInUnavailableException("The ledger did not answer the guardian check", e);
        }
    }

    private void sendSms(String phone, String text) {
        try {
            http.post()
                    .uri(notify.resolve("/internal/sms"))
                    .header("Authorization", "Bearer " + tokens.mintForService())
                    .body(Map.of("to", phone, "text", text, "purpose", "SIGN_IN_CODE"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new SignInUnavailableException("The SMS could not be sent", e);
        }
    }

    private long count(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    private void increment(String key, Duration window) {
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1) {
            redis.expire(key, window);
        }
    }

    private static String codeKey(String phone) {
        return "otp:code:" + phone;
    }

    private static String nameKey(String phone) {
        return "otp:name:" + phone;
    }

    private static String guessesKey(String phone) {
        return "otp:guesses:" + phone;
    }

    private static String hash(String phone, String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((phone + ":" + code).getBytes(UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /** The outcome of asking for a code. */
    public record CodeRequest(boolean throttled, String revealedCode) {
        static final CodeRequest ACCEPTED = new CodeRequest(false, null);
        static final CodeRequest THROTTLED = new CodeRequest(true, null);

        static CodeRequest revealed(String code) {
            return new CodeRequest(false, code);
        }
    }

    /** A service that sign-in depends on is down. Reported as a 503, so the parent knows to try again. */
    public static class SignInUnavailableException extends RuntimeException {
        public SignInUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
