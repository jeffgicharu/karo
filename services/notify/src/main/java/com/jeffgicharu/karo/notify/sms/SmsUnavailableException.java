package com.jeffgicharu.karo.notify.sms;

/** The provider could not be reached or failed; the same message may succeed later. */
public class SmsUnavailableException extends RuntimeException {

    public SmsUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
