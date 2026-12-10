package com.jeffgicharu.karo.notify.messages;

/** Why a family is being sent a message. Receipts and corrections are expected; reminders are not. */
public enum MessageKind {
    RECEIPT,
    REVERSAL,
    REMINDER;

    boolean isReminder() {
        return this == REMINDER;
    }
}
