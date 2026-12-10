package com.jeffgicharu.karo.gateway.status;

import java.time.Instant;
import java.util.List;

/**
 * The public status of Karo.
 *
 * @param status {@code operational} when every component is up, {@code degraded} when some are down,
 *     {@code down} when none respond
 */
public record StatusReport(String status, Instant checkedAt, List<Component> components) {

    /**
     * @param status {@code up}, {@code down}, {@code unknown}, or {@code provider-unavailable} when a third
     *     party (such as Safaricom's sandbox) says it is down
     * @param latencyMs how long the check took; null when it timed out
     */
    public record Component(String id, String name, String status, Long latencyMs) {}

    static String overall(List<Component> components) {
        long up = components.stream().filter(c -> "up".equals(c.status())).count();
        if (up == components.size()) {
            return "operational";
        }
        return up == 0 ? "down" : "degraded";
    }
}
