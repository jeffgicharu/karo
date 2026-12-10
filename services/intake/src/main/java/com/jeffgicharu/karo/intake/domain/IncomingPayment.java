package com.jeffgicharu.karo.intake.domain;

import com.jeffgicharu.karo.events.PaymentChannel;
import java.time.Instant;
import java.util.Objects;

/**
 * A payment notification after it has been parsed and normalised, before it is stored. Every channel
 * (M-Pesa, bank files, the bank feed) produces this same shape.
 *
 * @param rawPayload the notification exactly as received, kept for audit and dispute handling
 */
public record IncomingPayment(
        PaymentChannel channel,
        String collectionAccount,
        String externalReference,
        String accountReference,
        long amountMinor,
        String currency,
        Instant paidAt,
        String payerName,
        PayerPhone payerPhone,
        String narrative,
        String rawPayload) {

    public IncomingPayment {
        Objects.requireNonNull(channel, "channel");
        requireText(collectionAccount, "collectionAccount");
        requireText(externalReference, "externalReference");
        Objects.requireNonNull(paidAt, "paidAt");
        Objects.requireNonNull(rawPayload, "rawPayload");
        Objects.requireNonNull(payerPhone, "payerPhone");
        if (amountMinor <= 0) {
            throw new InvalidPaymentException("Amount must be positive, got " + amountMinor + " minor units");
        }
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new InvalidPaymentException("Currency must be an ISO 4217 code, got " + currency);
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidPaymentException(field + " is required");
        }
    }
}
