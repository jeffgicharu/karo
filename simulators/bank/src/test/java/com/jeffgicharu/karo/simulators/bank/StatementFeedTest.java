package com.jeffgicharu.karo.simulators.bank;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StatementFeedTest {

    @LocalServerPort
    int port;

    @Autowired
    TransactionStore store;

    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void returnsTransactionsAfterTheCursorOverSoap() throws Exception {
        var first = store.deposit("0120111222", 1_500_000, "CASH DEP ACHIENG", "MA-2023-0142", "GRACE OTIENO", null);
        store.deposit("0120111222", 2_200_000, "EFT HALIMA", null, null, "254700000104");

        String all = soap("0120111222", 0, "karo", "harambee-feed-local");
        assertThat(all)
                .contains("<ns2:Amount>15000.00</ns2:Amount>".replace("ns2:", ""))
                .contains("MA-2023-0142")
                .contains("CR")
                .contains("254700000104");

        String after = soap("0120111222", first.sequence(), "karo", "harambee-feed-local");
        assertThat(after).doesNotContain("MA-2023-0142").contains("EFT HALIMA");
    }

    @Test
    void demandsTheFeedCredentials() throws Exception {
        var response = post("0120111222", 0, "karo", "wrong");
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void publishesItsWsdlWithoutCredentials() throws Exception {
        var response = http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ws/statements.wsdl"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("GetTransactionsRequest").contains("StatementPort");
    }

    private String soap(String account, long after, String user, String password) throws Exception {
        var response = post(account, after, user, password);
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body().replaceAll("<(/?)[a-zA-Z0-9]+:", "<$1");
    }

    private HttpResponse<String> post(String account, long after, String user, String password) throws Exception {
        String envelope = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:hb="urn:harambee-bank:statements:v1">
                  <soapenv:Body>
                    <hb:GetTransactionsRequest>
                      <hb:AccountNumber>%s</hb:AccountNumber>
                      <hb:AfterSequence>%d</hb:AfterSequence>
                      <hb:MaxResults>50</hb:MaxResults>
                    </hb:GetTransactionsRequest>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(account, after);
        String auth = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        return http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ws"))
                        .header("Content-Type", "text/xml; charset=utf-8")
                        .header("SOAPAction", "\"\"")
                        .header("Authorization", "Basic " + auth)
                        .POST(HttpRequest.BodyPublishers.ofString(envelope))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
