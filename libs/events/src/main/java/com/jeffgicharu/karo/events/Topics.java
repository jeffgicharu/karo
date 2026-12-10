package com.jeffgicharu.karo.events;

/**
 * Kafka topics shared between services. A breaking change to an event's shape gets a new topic version
 * rather than an in-place change, so old and new consumers can run side by side during a deploy.
 */
public final class Topics {

    /** Every payment notification accepted by intake, from any channel. Keyed by collection account. */
    public static final String PAYMENTS_RECEIVED = "payments.received.v1";

    /**
     * Changes to a student's fee account that the family should hear about: payments applied, applications
     * reversed, and reminders requested. Keyed by student, so a family's messages stay in order.
     */
    public static final String STUDENT_ACCOUNTS = "student-accounts.v1";

    private Topics() {}
}
