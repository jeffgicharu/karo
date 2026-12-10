package com.jeffgicharu.karo.notify.sms;

/** The provider refused this particular message, for example because the number is invalid. Not retried. */
public class SmsRejectedException extends RuntimeException {

    public SmsRejectedException(String message) {
        super(message);
    }
}
