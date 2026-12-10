package com.jeffgicharu.karo.notify.sms;

import com.jeffgicharu.karo.notify.messages.NotifyProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * Sends through Africa's Talking's messaging API: a form post to {@code /version1/messaging} with the app's
 * API key in the {@code apiKey} header. The response lists each recipient with a status code; Karo sends to
 * one recipient per call.
 */
public class AfricasTalkingSmsSender implements SmsSender {

    /** Recipient status codes for a message the provider accepted for delivery. */
    private static final Set<Integer> ACCEPTED = Set.of(100, 101, 102);

    private final RestClient client;
    private final NotifyProperties.AfricasTalking settings;

    public AfricasTalkingSmsSender(RestClient.Builder builder, NotifyProperties.AfricasTalking settings) {
        this.settings = settings;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofSeconds(15));
        this.client = builder.clone()
                .baseUrl(settings.endpoint().toString())
                .requestFactory(requests)
                .defaultHeader("apiKey", settings.apiKey())
                .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public Sent send(String to, String message) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("username", settings.username());
        form.add("to", "+" + to);
        form.add("message", message);
        form.add("bulkSMSMode", "1");
        if (settings.senderId() != null && !settings.senderId().isBlank()) {
            form.add("from", settings.senderId());
        }
        JsonNode response;
        try {
            response = client.post()
                    .uri("/version1/messaging")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new SmsUnavailableException(
                    "Africa's Talking answered HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new SmsUnavailableException("Africa's Talking could not be reached", e);
        }
        JsonNode data = response == null ? null : response.path("SMSMessageData");
        JsonNode recipient = data == null ? null : data.path("Recipients").path(0);
        if (recipient == null || recipient.isMissingNode()) {
            String summary = data == null ? "no response" : data.path("Message").asString("no recipients");
            throw new SmsRejectedException("Africa's Talking sent nothing: " + summary);
        }
        int code = recipient.path("statusCode").asInt(-1);
        if (!ACCEPTED.contains(code)) {
            String status = recipient.path("status").asString("unknown");
            if (code >= 500) {
                throw new SmsUnavailableException(
                        "Africa's Talking failed the message: " + status + " (" + code + ")", null);
            }
            throw new SmsRejectedException("Africa's Talking refused the message: " + status + " (" + code + ")");
        }
        return new Sent(
                recipient.path("messageId").asString(null),
                recipient.path("cost").asString(null));
    }

    @Override
    public String provider() {
        return settings.sandbox() ? "africastalking-sandbox" : "africastalking";
    }
}
