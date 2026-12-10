package com.jeffgicharu.karo.intake.adapter.out.messaging;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.events.Topics;
import com.jeffgicharu.karo.intake.application.PaymentEvents;
import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import com.jeffgicharu.karo.messaging.Outbox;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class OutboxPaymentEvents implements PaymentEvents {

    private final Outbox outbox;

    OutboxPaymentEvents(Outbox outbox) {
        this.outbox = outbox;
    }

    @Override
    public void paymentReceived(UUID paymentId, IncomingPayment payment) {
        var event = new PaymentReceived(
                paymentId,
                payment.channel(),
                payment.collectionAccount(),
                payment.externalReference(),
                payment.accountReference(),
                payment.amountMinor(),
                payment.currency(),
                payment.paidAt(),
                payment.payerName(),
                payment.payerPhone().number(),
                payment.payerPhone().sha256(),
                payment.narrative());
        // One key per payment: spreads load across partitions and keeps any later events for the same
        // payment (a reversal, say) in order behind it.
        String key = payment.collectionAccount() + "/" + payment.externalReference();
        outbox.append(Topics.PAYMENTS_RECEIVED, key, PaymentReceived.TYPE, PaymentReceived.VERSION, event);
    }
}
