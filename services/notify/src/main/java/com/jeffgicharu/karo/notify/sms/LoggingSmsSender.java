package com.jeffgicharu.karo.notify.sms;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Used when no SMS provider is configured, as in local development. Logs that a message would have gone
 * out, with the number masked and without the text, which can contain sign-in codes.
 */
public class LoggingSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingSmsSender.class);

    @Override
    public Sent send(String to, String message) {
        String id = "log-" + UUID.randomUUID();
        log.info(
                "SMS {} to {} ({} characters) not sent: no SMS provider configured",
                id,
                Masking.phone(to),
                message.length());
        return new Sent(id, null);
    }

    @Override
    public String provider() {
        return "log";
    }
}
