package com.jeffgicharu.karo.notify.sms;

/** Delivers a text message to one phone number through an SMS provider. */
public interface SmsSender {

    /**
     * @param to the recipient in 2547XXXXXXXX form
     * @throws SmsRejectedException if the provider refuses this message for good
     * @throws SmsUnavailableException if the provider cannot take it now
     */
    Sent send(String to, String message);

    /** A short name for logs and health, such as {@code africastalking-sandbox}. */
    String provider();

    /**
     * @param messageId the provider's ID for the message
     * @param cost what the provider says it charged, as it reports it (for example {@code KES 0.8000}); may be
     *     null
     */
    record Sent(String messageId, String cost) {}
}
