package com.jeffgicharu.karo.notify.messages;

import java.net.URI;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param quietHours when families may be sent each kind of message
 * @param dispatch how pending messages are sent
 * @param africasTalking the SMS provider; without an API key, messages are logged instead of sent
 */
@ConfigurationProperties("karo.notify")
public record NotifyProperties(QuietHours quietHours, Dispatch dispatch, AfricasTalking africasTalking) {

    public NotifyProperties {
        quietHours = quietHours != null ? quietHours : new QuietHours(null, null, null, null, null, null);
        dispatch = dispatch != null ? dispatch : new Dispatch(null, null, null, null);
        africasTalking = africasTalking != null ? africasTalking : new AfricasTalking(null, null, null, null);
    }

    /**
     * Receipts and corrections go out every day inside their window; reminders only on the listed days and in a
     * narrower window. Anything outside its window waits for the next opening. Times are in {@code zone}.
     */
    public record QuietHours(
            ZoneId zone,
            LocalTime receiptsFrom,
            LocalTime receiptsUntil,
            LocalTime remindersFrom,
            LocalTime remindersUntil,
            Set<DayOfWeek> reminderDays) {
        public QuietHours {
            zone = zone != null ? zone : ZoneId.of("Africa/Nairobi");
            receiptsFrom = receiptsFrom != null ? receiptsFrom : LocalTime.of(6, 0);
            receiptsUntil = receiptsUntil != null ? receiptsUntil : LocalTime.of(21, 0);
            remindersFrom = remindersFrom != null ? remindersFrom : LocalTime.of(8, 0);
            remindersUntil = remindersUntil != null ? remindersUntil : LocalTime.of(19, 0);
            reminderDays = reminderDays != null && !reminderDays.isEmpty()
                    ? Set.copyOf(reminderDays)
                    : EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);
        }
    }

    /**
     * @param pollInterval how often to look for messages that are due
     * @param batchSize messages taken per pass
     * @param concurrency messages sent at the same time
     * @param maxAttempts attempts before a message is given up as failed
     */
    public record Dispatch(Duration pollInterval, Integer batchSize, Integer concurrency, Integer maxAttempts) {
        public Dispatch {
            pollInterval = pollInterval != null ? pollInterval : Duration.ofSeconds(2);
            batchSize = batchSize != null ? batchSize : 100;
            concurrency = concurrency != null ? concurrency : 8;
            maxAttempts = maxAttempts != null ? maxAttempts : 6;
        }
    }

    /**
     * @param username the Africa's Talking app username; {@code sandbox} uses the sandbox API
     * @param senderId an approved alphanumeric sender ID or short code; blank uses the provider's default
     * @param baseUrl overrides the API address, for tests
     */
    public record AfricasTalking(String username, String apiKey, String senderId, URI baseUrl) {
        public AfricasTalking {
            username = username == null || username.isBlank() ? "sandbox" : username;
        }

        public boolean usable() {
            return apiKey != null && !apiKey.isBlank();
        }

        public boolean sandbox() {
            return username.equals("sandbox");
        }

        public URI endpoint() {
            if (baseUrl != null) {
                return baseUrl;
            }
            return URI.create(sandbox() ? "https://api.sandbox.africastalking.com" : "https://api.africastalking.com");
        }
    }
}
