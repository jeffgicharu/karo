package com.jeffgicharu.karo.events;

import java.time.Instant;
import java.util.UUID;

/**
 * A payment that reached one of a school's collection accounts. Published once per distinct payment:
 * intake drops repeated notifications for the same {@code (channel, collectionAccount,
 * externalReference)} before publishing.
 *
 * @param paymentId intake's identifier for the payment
 * @param channel where the notification came from
 * @param collectionAccount the paybill short code or bank account number that received the money
 * @param externalReference the provider's unique reference, for example the M-Pesa transaction ID
 * @param accountReference what the payer typed as the account or reference, unmodified; may be blank
 * @param amountMinor the amount in the currency's minor unit (cents for KES)
 * @param currency ISO 4217 code
 * @param paidAt when the provider says the payment happened
 * @param payerName the payer's name as given by the provider; may be partial or blank
 * @param payerPhone the payer's phone number in 2547XXXXXXXX form, when the provider reveals it; may be
 *     partly masked with {@code *} (for example {@code 25470****149})
 * @param payerPhoneHash SHA-256 (hex) of the payer's phone number in 2547XXXXXXXX form, when known
 * @param narrative free text from a bank statement line; blank for M-Pesa
 */
public record PaymentReceived(
        UUID paymentId,
        PaymentChannel channel,
        String collectionAccount,
        String externalReference,
        String accountReference,
        long amountMinor,
        String currency,
        Instant paidAt,
        String payerName,
        String payerPhone,
        String payerPhoneHash,
        String narrative) {

    public static final String TYPE = "PaymentReceived";
    public static final int VERSION = 1;
}
