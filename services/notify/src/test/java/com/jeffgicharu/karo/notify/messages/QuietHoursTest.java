package com.jeffgicharu.karo.notify.messages;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class QuietHoursTest {

    static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    final QuietHours hours = new QuietHours(new NotifyProperties.QuietHours(null, null, null, null, null, null));

    @Test
    void sendsReceiptsStraightAwayDuringTheDay() {
        assertThat(hours.earliest(MessageKind.RECEIPT, at("2027-01-06T10:15"))).isEqualTo(at("2027-01-06T10:15"));
    }

    @Test
    void holdsALateNightReceiptUntilSixInTheMorning() {
        assertThat(hours.earliest(MessageKind.RECEIPT, at("2027-01-06T23:40"))).isEqualTo(at("2027-01-07T06:00"));
        assertThat(hours.earliest(MessageKind.RECEIPT, at("2027-01-07T04:59"))).isEqualTo(at("2027-01-07T06:00"));
        assertThat(hours.earliest(MessageKind.REVERSAL, at("2027-01-06T21:00"))).isEqualTo(at("2027-01-07T06:00"));
    }

    @Test
    void sendsRemindersOnlyOnWorkingDaysInOfficeHours() {
        // 9 January 2027 is a Saturday.
        assertThat(hours.earliest(MessageKind.REMINDER, at("2027-01-09T07:30"))).isEqualTo(at("2027-01-09T08:00"));
        assertThat(hours.earliest(MessageKind.REMINDER, at("2027-01-09T19:30"))).isEqualTo(at("2027-01-11T08:00"));
        assertThat(hours.earliest(MessageKind.REMINDER, at("2027-01-10T11:00"))).isEqualTo(at("2027-01-11T08:00"));
        assertThat(hours.earliest(MessageKind.RECEIPT, at("2027-01-10T11:00")))
                .as("receipts go out on Sundays too")
                .isEqualTo(at("2027-01-10T11:00"));
    }

    private static Instant at(String nairobiTime) {
        return LocalDateTime.parse(nairobiTime).atZone(NAIROBI).toInstant();
    }
}
