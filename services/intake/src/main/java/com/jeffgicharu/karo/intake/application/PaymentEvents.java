package com.jeffgicharu.karo.intake.application;

import com.jeffgicharu.karo.intake.domain.IncomingPayment;
import java.util.UUID;

/** Announces accepted payments to the rest of Karo. */
public interface PaymentEvents {

    /** Records a PaymentReceived event in the current transaction. */
    void paymentReceived(UUID paymentId, IncomingPayment payment);
}
