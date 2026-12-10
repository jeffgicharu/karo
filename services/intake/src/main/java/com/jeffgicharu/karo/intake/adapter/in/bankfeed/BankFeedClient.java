package com.jeffgicharu.karo.intake.adapter.in.bankfeed;

import com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap.GetTransactionsRequest;
import com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap.GetTransactionsResponse;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.HttpUrlConnectionMessageSender;

/** Calls the bank's GetTransactions SOAP operation with the bank-issued credentials. */
class BankFeedClient {

    private final WebServiceTemplate soap;

    BankFeedClient(BankFeedProperties properties) {
        var marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath(GetTransactionsRequest.class.getPackageName());
        String authorization = "Basic "
                + Base64.getEncoder()
                        .encodeToString(
                                (properties.username() + ":" + properties.password()).getBytes(StandardCharsets.UTF_8));
        var sender = new HttpUrlConnectionMessageSender() {
            @Override
            protected void prepareConnection(HttpURLConnection connection) throws IOException {
                super.prepareConnection(connection);
                connection.setRequestProperty("Authorization", authorization);
            }
        };
        sender.setConnectionTimeout(Duration.ofSeconds(5));
        sender.setReadTimeout(Duration.ofSeconds(20));
        this.soap = new WebServiceTemplate(marshaller);
        this.soap.setMessageSender(sender);
        this.soap.setDefaultUri(properties.endpoint().toString());
    }

    GetTransactionsResponse transactionsAfter(String accountNumber, long afterSequence, int pageSize) {
        var request = new GetTransactionsRequest();
        request.setAccountNumber(accountNumber);
        request.setAfterSequence(afterSequence);
        request.setMaxResults(pageSize);
        return (GetTransactionsResponse) soap.marshalSendAndReceive(request);
    }
}
