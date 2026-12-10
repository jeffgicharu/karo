package com.jeffgicharu.karo.gateway.identity;

import java.time.Duration;
import java.util.Locale;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Slows down password guessing. Failed sign-ins are counted per account and per client address in Redis;
 * past the limit, further attempts are refused until the window passes, even with the right password.
 */
@Component
public class SignInThrottle {

    static final int MAX_FAILURES_PER_ACCOUNT = 5;
    static final int MAX_FAILURES_PER_ADDRESS = 30;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final StringRedisTemplate redis;

    public SignInThrottle(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean isBlocked(String account, String address) {
        return count(accountKey(account)) >= MAX_FAILURES_PER_ACCOUNT
                || count(addressKey(address)) >= MAX_FAILURES_PER_ADDRESS;
    }

    public void recordFailure(String account, String address) {
        increment(accountKey(account));
        increment(addressKey(address));
    }

    public void recordSuccess(String account) {
        redis.delete(accountKey(account));
    }

    private long count(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    private void increment(String key) {
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1) {
            redis.expire(key, WINDOW);
        }
    }

    private static String accountKey(String account) {
        return "signin:failures:account:" + account.trim().toLowerCase(Locale.ROOT);
    }

    private static String addressKey(String address) {
        return "signin:failures:address:" + address;
    }
}
