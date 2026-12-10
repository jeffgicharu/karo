package com.jeffgicharu.karo.intake.domain;

/** A notification that cannot describe a real payment: missing reference, non-positive amount and so on. */
public class InvalidPaymentException extends RuntimeException {

    public InvalidPaymentException(String message) {
        super(message);
    }
}
