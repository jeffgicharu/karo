package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.Payments;
import com.jeffgicharu.karo.ledger.domain.payment.PaymentStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPayments implements Payments {

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcPayments(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public boolean recordForSchool(UUID schoolId, PaymentReceived payment) {
        return insert(schoolId, payment, PaymentStatus.UNMATCHED);
    }

    @Override
    public boolean recordUnrouted(PaymentReceived payment) {
        return insert(null, payment, PaymentStatus.UNROUTED);
    }

    private boolean insert(UUID schoolId, PaymentReceived payment, PaymentStatus status) {
        return jdbc.sql("""
                                insert into payment (id, school_id, channel, collection_account, external_reference,
                                                     account_reference, amount_minor, currency, paid_at, payer_name,
                                                     payer_phone, payer_phone_hash, narrative, status, unallocated_minor,
                                                     received_at)
                                values (:id, :schoolId, :channel, :collectionAccount, :externalReference,
                                        :accountReference, :amount, :currency, :paidAt, :payerName,
                                        :payerPhone, :payerPhoneHash, :narrative, :status, :amount, :receivedAt)
                                on conflict on constraint payment_natural_key do nothing
                                """)
                        .param("id", payment.paymentId())
                        .param("schoolId", schoolId)
                        .param("channel", payment.channel().name())
                        .param("collectionAccount", payment.collectionAccount())
                        .param("externalReference", payment.externalReference())
                        .param("accountReference", payment.accountReference())
                        .param("amount", payment.amountMinor())
                        .param("currency", payment.currency())
                        .param("paidAt", Timestamp.from(payment.paidAt()))
                        .param("payerName", payment.payerName())
                        .param("payerPhone", payment.payerPhone())
                        .param("payerPhoneHash", payment.payerPhoneHash())
                        .param("narrative", payment.narrative())
                        .param("status", status.name())
                        .param("receivedAt", Timestamp.from(clock.instant()))
                        .update()
                == 1;
    }

    @Override
    public Optional<OpenPayment> lockForAllocation(UUID schoolId, UUID paymentId) {
        return jdbc.sql("""
                        select id, school_id, channel, external_reference, unallocated_minor, paid_at
                        from payment
                        where id = :id and school_id = :schoolId
                        for update
                        """)
                .param("id", paymentId)
                .param("schoolId", schoolId)
                .query((rs, n) -> new OpenPayment(
                        rs.getObject("id", UUID.class),
                        rs.getObject("school_id", UUID.class),
                        rs.getString("channel"),
                        rs.getString("external_reference"),
                        rs.getLong("unallocated_minor"),
                        rs.getTimestamp("paid_at").toInstant()))
                .optional();
    }

    @Override
    public void recordAllocation(Allocation allocation) {
        jdbc.sql("""
                        insert into payment_allocation (id, school_id, payment_id, student_id, amount_minor, method,
                                                        confidence, reason, decided_by, journal_entry_id,
                                                        receipt_number, decided_at)
                        values (:id, :schoolId, :paymentId, :studentId, :amount, :method,
                                :confidence, :reason, :decidedBy, :journalEntryId, :receiptNumber, :decidedAt)
                        """)
                .param("id", allocation.id())
                .param("schoolId", allocation.schoolId())
                .param("paymentId", allocation.paymentId())
                .param("studentId", allocation.studentId())
                .param("amount", allocation.amountMinor())
                .param("method", allocation.method().name())
                .param("confidence", allocation.confidence())
                .param("reason", allocation.reason())
                .param("decidedBy", allocation.decidedBy())
                .param("journalEntryId", allocation.journalEntryId())
                .param("receiptNumber", allocation.receiptNumber())
                .param("decidedAt", Timestamp.from(clock.instant()))
                .update();
        int updated = jdbc.sql("""
                        update payment
                        set unallocated_minor = unallocated_minor - :amount,
                            status = case when unallocated_minor - :amount = 0 then 'MATCHED'
                                          else 'PARTIALLY_ALLOCATED' end
                        where id = :paymentId and school_id = :schoolId and unallocated_minor >= :amount
                        """)
                .param("amount", allocation.amountMinor())
                .param("paymentId", allocation.paymentId())
                .param("schoolId", allocation.schoolId())
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Payment " + allocation.paymentId() + " cannot take this allocation");
        }
    }
}
