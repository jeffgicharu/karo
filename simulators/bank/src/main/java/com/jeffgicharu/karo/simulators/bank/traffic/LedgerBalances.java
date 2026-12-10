package com.jeffgicharu.karo.simulators.bank.traffic;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * What each demo family owes, from the ledger's demo-only feed on the private network, refreshed every few
 * minutes and kept up to date in between with what the simulator itself has paid.
 */
class LedgerBalances {

    static final Duration REFRESH = Duration.ofMinutes(10);
    private static final Logger log = LoggerFactory.getLogger(LedgerBalances.class);

    private final RestClient client;
    private final Clock clock;
    private Map<String, Long> balances = Map.of();
    private Instant fetchedAt = Instant.MIN;

    LedgerBalances(RestClient.Builder builder, TrafficProperties properties, Clock clock) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(3));
        requests.setReadTimeout(Duration.ofSeconds(10));
        this.client = builder.clone()
                .baseUrl(properties.ledgerUrl().toString())
                .requestFactory(requests)
                .build();
        this.clock = clock;
    }

    /** Admission number to balance in cents; empty when the ledger cannot be reached, so nobody is paid for. */
    synchronized Map<String, Long> current() {
        if (fetchedAt.plus(REFRESH).isBefore(clock.instant())) {
            try {
                List<Balance> fetched = client.get()
                        .uri("/internal/demo/balances")
                        .retrieve()
                        .body(new ParameterizedTypeReference<List<Balance>>() {});
                var next = new HashMap<String, Long>();
                for (Balance balance : fetched == null ? List.<Balance>of() : fetched) {
                    next.put(balance.admissionNumber(), balance.balanceMinor());
                }
                balances = next;
                fetchedAt = clock.instant();
            } catch (RuntimeException e) {
                log.warn("Could not read the demo balances from the ledger: {}", e.getMessage());
                balances = Map.of();
                fetchedAt = clock.instant().minus(REFRESH).plus(Duration.ofMinutes(1));
            }
        }
        return Map.copyOf(balances);
    }

    /** Takes a payment off a family's balance until the next refresh brings the ledger's own figure. */
    synchronized void paid(String admissionNumber, long amountMinor) {
        var next = new HashMap<>(balances);
        next.computeIfPresent(admissionNumber, (key, balance) -> balance - amountMinor);
        balances = next;
    }

    record Balance(String admissionNumber, String guardianPhoneHash, long balanceMinor) {}
}
