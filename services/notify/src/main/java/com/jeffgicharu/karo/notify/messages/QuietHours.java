package com.jeffgicharu.karo.notify.messages;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;

/**
 * When a message may go out. A parent who pays at 23:40 gets the receipt at 06:00, not at midnight; a
 * reminder asked for on a Saturday evening waits for Monday morning.
 */
public class QuietHours {

    private final NotifyProperties.QuietHours rules;

    public QuietHours(NotifyProperties.QuietHours rules) {
        this.rules = rules;
    }

    /** The earliest moment, at or after {@code at}, when a message of this kind may be sent. */
    public Instant earliest(MessageKind kind, Instant at) {
        LocalTime from = kind.isReminder() ? rules.remindersFrom() : rules.receiptsFrom();
        LocalTime until = kind.isReminder() ? rules.remindersUntil() : rules.receiptsUntil();
        ZonedDateTime candidate = at.atZone(rules.zone());
        for (int day = 0; day < 8; day++) {
            LocalDate date = candidate.toLocalDate();
            boolean openDay = !kind.isReminder() || rules.reminderDays().contains(date.getDayOfWeek());
            if (openDay && candidate.toLocalTime().isBefore(until)) {
                return candidate.toLocalTime().isBefore(from)
                        ? date.atTime(from).atZone(rules.zone()).toInstant()
                        : candidate.toInstant();
            }
            candidate = date.plusDays(1).atStartOfDay(rules.zone());
        }
        throw new IllegalStateException("No sending window for " + kind + " within a week: check the settings");
    }
}
