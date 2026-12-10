package com.jeffgicharu.karo.gateway.status;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Checks each internal service's health, in parallel, and caches the answer briefly.
 *
 * <p>Besides each service, two shared components are reported from what the services say about them:
 * the database (from the ledger) and event streaming (from intake).
 */
@Service
public class StatusService implements AutoCloseable {

    private final StatusProperties properties;
    private final RestClient http;
    private final Clock clock;
    private final ExecutorService checks = Executors.newVirtualThreadPerTaskExecutor();

    private volatile StatusReport cached;

    public StatusService(StatusProperties properties, RestClient.Builder builder, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(properties.timeout());
        requests.setReadTimeout(properties.timeout());
        this.http = builder.requestFactory(requests).build();
    }

    public StatusReport current() {
        StatusReport report = cached;
        Instant now = clock.instant();
        if (report == null || report.checkedAt().plus(properties.cacheFor()).isBefore(now)) {
            report = check(now);
            cached = report;
        }
        return report;
    }

    private StatusReport check(Instant now) {
        List<CompletableFuture<Check>> futures = properties.services().stream()
                .map(service -> CompletableFuture.supplyAsync(() -> check(service), checks))
                .toList();
        List<StatusReport.Component> components = new ArrayList<>();
        components.add(new StatusReport.Component("gateway", "API gateway", "up", 0L));
        String database = "unknown";
        String streaming = "unknown";
        String mpesa = "unknown";
        String bankFeed = "unknown";
        for (CompletableFuture<Check> future : futures) {
            Check result = future.join();
            components.add(result.component());
            if ("ledger".equals(result.component().id())) {
                database = result.dependency("db");
            }
            if ("intake".equals(result.component().id())) {
                streaming = result.dependency("kafka");
                mpesa = result.optionalDependency("daraja");
                bankFeed = result.optionalDependency("bankFeed");
            }
        }
        components.add(new StatusReport.Component("database", "Database", database, null));
        components.add(new StatusReport.Component("streaming", "Event streaming", streaming, null));
        components.add(new StatusReport.Component("mpesa", "M-Pesa connection (sandbox)", mpesa, null));
        components.add(new StatusReport.Component("bank-feed", "Bank feed (simulated bank)", bankFeed, null));
        return new StatusReport(StatusReport.overall(components), now, List.copyOf(components));
    }

    @SuppressWarnings("unchecked")
    private Check check(StatusProperties.Service service) {
        long started = System.nanoTime();
        try {
            Map<String, Object> health =
                    http.get().uri(service.healthUrl()).retrieve().body(Map.class);
            long latency = (System.nanoTime() - started) / 1_000_000;
            boolean up = health != null && "UP".equals(health.get("status"));
            Map<String, Object> parts = health != null && health.get("components") instanceof Map<?, ?> map
                    ? (Map<String, Object>) map
                    : Map.of();
            return new Check(
                    new StatusReport.Component(service.id(), service.name(), up ? "up" : "down", latency), parts);
        } catch (RestClientException e) {
            // A 503 from actuator means the service answered but reported itself down.
            return new Check(new StatusReport.Component(service.id(), service.name(), "down", null), Map.of());
        }
    }

    @Override
    public void close() {
        checks.close();
    }

    private record Check(StatusReport.Component component, Map<String, Object> dependencies) {

        /** UP means up; anything else, including UNKNOWN, is reported as unknown rather than down. */
        String optionalDependency(String name) {
            if (dependencies.get(name) instanceof Map<?, ?> dependency) {
                return switch (String.valueOf(dependency.get("status"))) {
                    case "UP" -> "up";
                    case "SANDBOX_UNAVAILABLE" -> "provider-unavailable";
                    default -> "unknown";
                };
            }
            return "unknown";
        }

        String dependency(String name) {
            if (dependencies.get(name) instanceof Map<?, ?> dependency) {
                return "UP".equals(dependency.get("status")) ? "up" : "down";
            }
            return "up".equals(component.status()) ? "unknown" : "down";
        }
    }
}
