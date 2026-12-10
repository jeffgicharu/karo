package com.jeffgicharu.karo.intake.adapter.in.bankfeed;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * A bank's SOAP statement feed, polled for new transactions on the listed accounts.
 *
 * @param endpoint the bank's SOAP endpoint
 * @param username the feed credentials the bank issued
 * @param accounts the school accounts at this bank to poll
 */
@ConfigurationProperties("karo.bank-feed")
public record BankFeedProperties(
        boolean enabled,
        URI endpoint,
        String username,
        String password,
        Duration pollInterval,
        Integer pageSize,
        List<String> accounts) {

    public BankFeedProperties {
        pollInterval = pollInterval != null ? pollInterval : Duration.ofSeconds(30);
        pageSize = pageSize != null ? pageSize : 100;
        accounts = accounts != null ? List.copyOf(accounts) : List.of();
    }
}
