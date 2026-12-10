package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.intake.domain.Amounts;
import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import com.jeffgicharu.karo.intake.domain.InvalidPaymentException;
import com.jeffgicharu.karo.intake.domain.PayerPhone;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Turns a Daraja C2B confirmation into Karo's channel-neutral {@link IncomingPayment}. */
final class C2bNotificationMapper {

    /** Daraja sends local Kenyan time with no zone. */
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    private static final DateTimeFormatter TRANS_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private C2bNotificationMapper() {}

    static IncomingPayment toIncomingPayment(C2bNotification notification, String rawPayload) {
        return new IncomingPayment(
                PaymentChannel.MPESA_C2B,
                trim(notification.businessShortCode()),
                trim(notification.transId()),
                trim(notification.billRefNumber()),
                Amounts.toMinorUnits(notification.transAmount()),
                "KES",
                paidAt(notification.transTime()),
                payerName(notification),
                PayerPhone.parse(notification.msisdn()),
                null,
                rawPayload);
    }

    private static java.time.Instant paidAt(String transTime) {
        if (transTime == null || transTime.isBlank()) {
            throw new InvalidPaymentException("TransTime is missing");
        }
        try {
            return LocalDateTime.parse(transTime.trim(), TRANS_TIME)
                    .atZone(NAIROBI)
                    .toInstant();
        } catch (DateTimeParseException e) {
            throw new InvalidPaymentException("TransTime is not in yyyyMMddHHmmss form: " + transTime);
        }
    }

    private static String payerName(C2bNotification n) {
        String name = Stream.of(n.firstName(), n.middleName(), n.lastName())
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .collect(Collectors.joining(" "));
        return name.isEmpty() ? null : name;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
