package com.jeffgicharu.karo.intake.adapter.out.daraja;

import com.jeffgicharu.karo.intake.adapter.in.mpesa.DarajaProperties;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * The parts of Safaricom's Daraja API intake uses: an OAuth token, C2B URL registration, and the sandbox's
 * payment simulator. Tokens are cached until shortly before they expire.
 */
public class DarajaClient {

    private final RestClient http;
    private final DarajaProperties properties;
    private final Clock clock;

    private volatile String token;
    private volatile Instant tokenExpires = Instant.EPOCH;

    public DarajaClient(RestClient.Builder http, DarajaProperties properties, Clock clock) {
        this.http = http.baseUrl(properties.baseUrl().toString()).build();
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Registers intake's validation and confirmation URLs for the configured paybill, through version 1 of
     * the endpoint and, if that fails, version 2.
     */
    public DarajaResponse registerCallbacks() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ShortCode", properties.shortCode());
        body.put("ResponseType", "Completed");
        body.put("ConfirmationURL", properties.confirmationUrl().toString());
        body.put("ValidationURL", properties.validationUrl().toString());
        DarajaResponse v1 = post("/mpesa/c2b/v1/registerurl", body);
        return v1.success() ? v1 : post("/mpesa/c2b/v2/registerurl", body);
    }

    /**
     * Asks the sandbox to make a paybill payment, which Safaricom then reports to the confirmation URL like a
     * real one. Daraja takes whole shillings.
     */
    public DarajaResponse simulatePayment(long amountShillings, String msisdn, String billReference) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ShortCode", properties.shortCode());
        body.put("CommandID", "CustomerPayBillOnline");
        body.put("Amount", amountShillings);
        body.put("Msisdn", msisdn);
        body.put("BillRefNumber", billReference);
        return post("/mpesa/c2b/v1/simulate", body);
    }

    private DarajaResponse post(String path, Map<String, Object> body) {
        try {
            Map<?, ?> response = http.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken())
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return DarajaResponse.from(response);
        } catch (RestClientResponseException e) {
            // Daraja reports validation failures as HTTP 400 with its own error code in the body.
            return DarajaResponse.failure(e.getStatusCode().value(), e.getResponseBodyAsString());
        }
    }

    synchronized String accessToken() {
        Instant now = clock.instant();
        if (token != null && now.isBefore(tokenExpires)) {
            return token;
        }
        String credentials = Base64.getEncoder()
                .encodeToString((properties.consumerKey() + ":" + properties.consumerSecret())
                        .getBytes(StandardCharsets.UTF_8));
        Map<?, ?> response = http.get()
                .uri("/oauth/v1/generate?grant_type=client_credentials")
                .header(HttpHeaders.AUTHORIZATION, "Basic " + credentials)
                .retrieve()
                .body(Map.class);
        if (response == null || response.get("access_token") == null) {
            throw new IllegalStateException("Daraja returned no access token");
        }
        Object expiresIn = response.get("expires_in");
        long lifetime = expiresIn == null ? 3599 : Long.parseLong(String.valueOf(expiresIn));
        token = String.valueOf(response.get("access_token"));
        tokenExpires = now.plusSeconds(Math.max(60, lifetime - 120));
        return token;
    }

    /**
     * Daraja's answer. Success has {@code ResponseCode} "0"; failures carry an error code and message.
     *
     * @param httpStatus 200 for answers that came back normally
     */
    public record DarajaResponse(boolean success, int httpStatus, String code, String description) {

        static DarajaResponse from(Map<?, ?> body) {
            if (body == null) {
                return new DarajaResponse(false, 200, null, "empty response");
            }
            String code =
                    String.valueOf(body.containsKey("ResponseCode") ? body.get("ResponseCode") : body.get("errorCode"));
            String description = String.valueOf(
                    body.containsKey("ResponseDescription")
                            ? body.get("ResponseDescription")
                            : body.get("errorMessage"));
            return new DarajaResponse("0".equals(code), 200, code, description);
        }

        /** Daraja's error bodies carry {@code errorCode} and {@code errorMessage}, often pretty-printed. */
        static DarajaResponse failure(int status, String body) {
            try {
                var json = JSON.readTree(body == null ? "{}" : body);
                if (json.hasNonNull("errorCode")) {
                    return new DarajaResponse(
                            false,
                            status,
                            json.get("errorCode").asString(),
                            json.path("errorMessage").asString(""));
                }
            } catch (tools.jackson.core.JacksonException e) {
                // not JSON: keep the start of the body below
            }
            String trimmed = body == null ? "" : body.length() > 300 ? body.substring(0, 300) : body;
            return new DarajaResponse(false, status, null, trimmed.strip());
        }

        private static final tools.jackson.databind.json.JsonMapper JSON =
                tools.jackson.databind.json.JsonMapper.builder().build();
    }
}
