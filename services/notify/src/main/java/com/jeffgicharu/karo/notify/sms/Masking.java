package com.jeffgicharu.karo.notify.sms;

/** Keeps phone numbers out of logs: 254712345678 becomes 2547*****678. */
public final class Masking {

    private Masking() {}

    public static String phone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "***";
        }
        return phone.substring(0, 4) + "*".repeat(phone.length() - 7) + phone.substring(phone.length() - 3);
    }
}
