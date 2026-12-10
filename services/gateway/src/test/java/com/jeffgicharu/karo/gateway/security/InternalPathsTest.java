package com.jeffgicharu.karo.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.testing.PostgresContainer;
import com.jeffgicharu.karo.testing.RedisContainer;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Internal paths answer 404 from outside, checked over real HTTP: a server's error handling (the dispatch to
 * /error) behaves differently from a mocked request, and that difference once turned the 404 into a 403.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresContainer.class, RedisContainer.class})
class InternalPathsTest {

    @LocalServerPort
    int port;

    @Test
    void internalPathsAreNotFoundSignedInOrNot() throws Exception {
        var cookies = new CookieManager();
        var http = HttpClient.newBuilder().cookieHandler(cookies).build();

        assertThat(get(http, "/api/ledger/internal/demo/balances")).isEqualTo(404);

        get(http, "/api/session");
        String csrf = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElseThrow();
        var signIn = http.send(
                HttpRequest.newBuilder(uri("/api/session/demo"))
                        .header("Content-Type", "application/json")
                        .header("X-XSRF-TOKEN", csrf)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"persona\":\"bursar\"}"))
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(signIn.statusCode()).isEqualTo(200);

        assertThat(get(http, "/api/ledger/internal/demo/balances")).isEqualTo(404);
        assertThat(get(http, "/api/ledger/internal/guardians?phone=254700000103"))
                .isEqualTo(404);
        assertThat(get(http, "/api/notify/internal/sms")).isEqualTo(404);
    }

    private int get(HttpClient http, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
