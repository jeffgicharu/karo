package com.jeffgicharu.karo.intake.application;

import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accepts a payment notification from any channel. A payment is stored and announced exactly once,
 * however many times its notification arrives: the store and the event commit together, and a repeat is
 * recognised by its natural key.
 */
@Service
public class PaymentIntake {

    private static final Logger log = LoggerFactory.getLogger(PaymentIntake.class);

    private final ReceivedPayments payments;
    private final PaymentEvents events;
    private final MeterRegistry meters;

    public PaymentIntake(ReceivedPayments payments, PaymentEvents events, MeterRegistry meters) {
        this.payments = payments;
        this.events = events;
        this.meters = meters;
    }

    @Transactional
    public Outcome accept(IncomingPayment payment) {
        Optional<UUID> stored = payments.saveIfNew(payment);
        String channel = payment.channel().name();
        if (stored.isEmpty()) {
            meters.counter("karo.intake.payments", "channel", channel, "outcome", "duplicate")
                    .increment();
            log.info(
                    "Ignored repeated {} notification {} for account {}",
                    channel,
                    payment.externalReference(),
                    payment.collectionAccount());
            return Outcome.DUPLICATE;
        }
        events.paymentReceived(stored.get(), payment);
        meters.counter("karo.intake.payments", "channel", channel, "outcome", "accepted")
                .increment();
        return Outcome.ACCEPTED;
    }

    /** What happened to a notification. */
    public enum Outcome {
        ACCEPTED,
        DUPLICATE
    }
}
