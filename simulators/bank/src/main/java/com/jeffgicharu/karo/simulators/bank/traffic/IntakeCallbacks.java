package com.jeffgicharu.karo.simulators.bank.traffic;

import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Posts to intake's C2B callbacks exactly as Safaricom does: validation first, then confirmation. */
class IntakeCallbacks {

    private final RestClient client;
    private final String token;

    IntakeCallbacks(RestClient.Builder builder, TrafficProperties properties) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(3));
        requests.setReadTimeout(Duration.ofSeconds(10));
        this.client = builder.clone()
                .baseUrl(properties.intakeUrl().toString())
                .requestFactory(requests)
                .build();
        this.token = properties.callbackToken();
    }

    void send(C2bNotification payment) {
        post("validate", payment);
        post("confirm", payment);
    }

    /** Safaricom re-sends a confirmation it thinks was not received; intake must take it once. */
    void resend(C2bNotification payment) {
        post("confirm", payment);
    }

    private void post(String step, C2bNotification payment) {
        client.post()
                .uri("/c2b/{token}/{step}", token, step)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payment)
                .retrieve()
                .toBodilessEntity();
    }
}
