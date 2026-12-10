package com.jeffgicharu.karo.notify.sms;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jeffgicharu.karo.notify.messages.NotifyProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** Against a local stand-in for the Africa's Talking messaging API, answering as the real one does. */
class AfricasTalkingSmsSenderTest {

    HttpServer server;
    final AtomicReference<String> answer = new AtomicReference<>();
    final AtomicReference<Integer> status = new AtomicReference<>(201);
    final AtomicReference<Map<String, String>> form = new AtomicReference<>();
    final AtomicReference<String> apiKey = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/version1/messaging", exchange -> {
            apiKey.set(exchange.getRequestHeaders().getFirst("apiKey"));
            String body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
            form.set(Arrays.stream(body.split("&"))
                    .map(pair -> pair.split("=", 2))
                    .collect(Collectors.toMap(p -> p[0], p -> URLDecoder.decode(p[1], UTF_8))));
            byte[] reply = answer.get().getBytes(UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void postsTheMessageAndReturnsTheProvidersIdAndCost() {
        answer.set("""
                {"SMSMessageData":{"Message":"Sent to 1/1 Total Cost: KES 0.8000","Recipients":[
                  {"statusCode":101,"number":"+254700000103","status":"Success","cost":"KES 0.8000",
                   "messageId":"ATPid_SampleTxnId123"}]}}
                """);

        var sent = sender("KARO").send("254700000103", "Mwangaza Academy: KES 15,000 received.");

        assertThat(sent).isEqualTo(new SmsSender.Sent("ATPid_SampleTxnId123", "KES 0.8000"));
        assertThat(apiKey.get()).isEqualTo("test-key");
        assertThat(form.get())
                .containsEntry("username", "sandbox")
                .containsEntry("to", "+254700000103")
                .containsEntry("message", "Mwangaza Academy: KES 15,000 received.")
                .containsEntry("from", "KARO");
    }

    @Test
    void doesNotRetryAMessageTheProviderRefuses() {
        answer.set("""
                {"SMSMessageData":{"Message":"Sent to 0/1 Total Cost: 0","Recipients":[
                  {"statusCode":403,"number":"+254700000999","status":"InvalidPhoneNumber","cost":"0","messageId":"None"}]}}
                """);

        assertThatThrownBy(() -> sender(null).send("254700000999", "Hello"))
                .isInstanceOf(SmsRejectedException.class)
                .hasMessageContaining("InvalidPhoneNumber");
        assertThat(form.get()).doesNotContainKey("from");
    }

    @Test
    void retriesWhenTheProviderFails() {
        status.set(500);
        answer.set("{\"error\":\"Internal server error\"}");

        assertThatThrownBy(() -> sender(null).send("254700000103", "Hello"))
                .isInstanceOf(SmsUnavailableException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void treatsAWrongApiKeyAsAnOutageNotAReasonToDropMessages() {
        status.set(401);
        answer.set("The supplied authentication is invalid");

        assertThatThrownBy(() -> sender(null).send("254700000103", "Hello"))
                .isInstanceOf(SmsUnavailableException.class);
    }

    private AfricasTalkingSmsSender sender(String senderId) {
        var settings = new NotifyProperties.AfricasTalking(
                "sandbox",
                "test-key",
                senderId,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
        return new AfricasTalkingSmsSender(RestClient.builder(), settings);
    }
}
