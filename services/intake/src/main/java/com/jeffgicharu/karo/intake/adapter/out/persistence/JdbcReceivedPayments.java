package com.jeffgicharu.karo.intake.adapter.out.persistence;

import com.jeffgicharu.karo.intake.application.ReceivedPayments;
import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReceivedPayments implements ReceivedPayments {

    private final JdbcClient jdbc;

    JdbcReceivedPayments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> saveIfNew(IncomingPayment payment) {
        return jdbc.sql("""
                        insert into received_payment (
                            id, channel, collection_account, external_reference, account_reference,
                            amount_minor, currency, paid_at, payer_name, payer_phone, payer_phone_hash,
                            narrative, raw_payload)
                        values (
                            :id, :channel, :collectionAccount, :externalReference, :accountReference,
                            :amountMinor, :currency, :paidAt, :payerName, :payerPhone, :payerPhoneHash,
                            :narrative, cast(:rawPayload as jsonb))
                        on conflict on constraint received_payment_natural_key do nothing
                        returning id
                        """)
                .param("id", UUID.randomUUID())
                .param("channel", payment.channel().name())
                .param("collectionAccount", payment.collectionAccount())
                .param("externalReference", payment.externalReference())
                .param("accountReference", payment.accountReference())
                .param("amountMinor", payment.amountMinor())
                .param("currency", payment.currency())
                .param("paidAt", Timestamp.from(payment.paidAt()))
                .param("payerName", payment.payerName())
                .param("payerPhone", payment.payerPhone().number())
                .param("payerPhoneHash", payment.payerPhone().sha256())
                .param("narrative", payment.narrative())
                .param("rawPayload", payment.rawPayload())
                .query(UUID.class)
                .optional();
    }
}
