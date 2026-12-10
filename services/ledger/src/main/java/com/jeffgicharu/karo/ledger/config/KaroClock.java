package com.jeffgicharu.karo.ledger.config;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.function.Supplier;

/**
 * The ledger's one source of the current time. Every command reads "now" from here rather than from the
 * database, so records can be written as of another moment when history is replayed: the demo school's past
 * term is rebuilt each night through the same commands a school uses, with the dates it happened on.
 *
 * <p>Outside a replay it is simply the system clock.
 */
public final class KaroClock extends Clock {

    private static final ThreadLocal<Instant> REPLAY = new ThreadLocal<>();

    private final Clock system;

    public KaroClock(Clock system) {
        this.system = system;
    }

    /** Runs work as of a past moment, on this thread only. */
    public static <T> T at(Instant moment, Supplier<T> work) {
        Instant previous = REPLAY.get();
        REPLAY.set(moment);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                REPLAY.remove();
            } else {
                REPLAY.set(previous);
            }
        }
    }

    public static void at(Instant moment, Runnable work) {
        at(moment, () -> {
            work.run();
            return null;
        });
    }

    /** Whether this thread is replaying history, whose events must not be announced as news. */
    public static boolean replaying() {
        return REPLAY.get() != null;
    }

    @Override
    public Instant instant() {
        Instant replayed = REPLAY.get();
        return replayed != null ? replayed : system.instant();
    }

    @Override
    public ZoneId getZone() {
        return system.getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return new KaroClock(system.withZone(zone));
    }
}
