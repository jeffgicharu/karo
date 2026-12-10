package com.jeffgicharu.karo.intake.application;

import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import java.util.Optional;
import java.util.UUID;

/** Storage for accepted payments. */
public interface ReceivedPayments {

    /**
     * Stores the payment unless one with the same channel, collection account and external reference is
     * already stored.
     *
     * @return the new payment's ID, or empty if it is a repeat of a stored payment
     */
    Optional<UUID> saveIfNew(IncomingPayment payment);
}
