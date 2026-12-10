package com.jeffgicharu.karo.events;

/**
 * Kafka record headers carried by every Karo event. The record value is the payload alone; identity and
 * type metadata travel in headers so consumers can de-duplicate and route without parsing the body.
 */
public final class EventHeaders {

    public static final String EVENT_ID = "karo-event-id";
    public static final String EVENT_TYPE = "karo-event-type";
    public static final String EVENT_VERSION = "karo-event-version";
    public static final String OCCURRED_AT = "karo-occurred-at";

    private EventHeaders() {}
}
