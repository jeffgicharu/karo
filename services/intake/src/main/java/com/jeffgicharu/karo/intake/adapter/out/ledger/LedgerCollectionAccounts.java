package com.jeffgicharu.karo.intake.adapter.out.ledger;

import com.jeffgicharu.karo.intake.application.CollectionAccounts;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks the ledger for the caller's school's accounts, forwarding the caller's own token. The ledger answers
 * only for the school in that token, so a bursar can never claim another school's account.
 */
@Component
class LedgerCollectionAccounts implements CollectionAccounts {

    private final RestClient http;

    LedgerCollectionAccounts(RestClient.Builder http, @Value("${karo.services.ledger}") URI ledger) {
        this.http = http.baseUrl(ledger.toString()).build();
    }

    @Override
    public boolean isBankAccountOf(String accountNumber, String callerToken) {
        try {
            List<Map<String, Object>> accounts = http.get()
                    .uri("/collection-accounts")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + callerToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return accounts != null
                    && accounts.stream()
                            .anyMatch(a -> "BANK_ACCOUNT".equals(a.get("channel"))
                                    && accountNumber.equals(String.valueOf(a.get("accountNumber"))
                                            .replaceAll("\\s", "")));
        } catch (RestClientException e) {
            throw new IllegalStateException("The ledger could not confirm the account", e);
        }
    }
}
