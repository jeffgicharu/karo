package com.jeffgicharu.karo.notify.sms;

/** Delivers a text message to one phone number through an SMS provider. */
public interface SmsSender {

    /**
     * @param to the recipient in 2547XXXXXXXX form
     * @return the provider's message ID
     */
    String send(String to, String message);
}
