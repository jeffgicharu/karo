package com.jeffgicharu.karo.events;

/**
 * Kafka topics shared between services. A breaking change to an event's shape gets a new topic version
 * rather than an in-place change, so old and new consumers can run side by side during a deploy.
 */
public final class Topics {

    /** Every payment notification accepted by intake, from any channel. Keyed by collection account. */
    public static final String PAYMENTS_RECEIVED = "payments.received.v1";

    private Topics() {}
}
