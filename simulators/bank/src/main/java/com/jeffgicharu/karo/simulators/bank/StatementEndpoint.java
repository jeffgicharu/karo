package com.jeffgicharu.karo.simulators.bank;

import com.jeffgicharu.karo.simulators.bank.soap.CreditDebit;
import com.jeffgicharu.karo.simulators.bank.soap.GetTransactionsRequest;
import com.jeffgicharu.karo.simulators.bank.soap.GetTransactionsResponse;
import com.jeffgicharu.karo.simulators.bank.soap.Transaction;
import java.math.BigDecimal;
import javax.xml.datatype.DatatypeFactory;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/** The SOAP operation clients poll: transactions on an account after a sequence number. */
@Endpoint
class StatementEndpoint {

    static final String NAMESPACE = "urn:harambee-bank:statements:v1";

    private final TransactionStore store;
    private final DatatypeFactory dates;

    StatementEndpoint(TransactionStore store) throws Exception {
        this.store = store;
        this.dates = DatatypeFactory.newInstance();
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "GetTransactionsRequest")
    @ResponsePayload
    GetTransactionsResponse transactions(@RequestPayload GetTransactionsRequest request) {
        var page = store.after(request.getAccountNumber(), request.getAfterSequence(), request.getMaxResults());
        var response = new GetTransactionsResponse();
        response.setAccountNumber(request.getAccountNumber());
        response.setHasMore(page.hasMore());
        for (BankTransaction t : page.transactions()) {
            var transaction = new Transaction();
            transaction.setSequence(t.sequence());
            transaction.setTransactionId(t.transactionId());
            transaction.setValueDate(dates.newXMLGregorianCalendar(t.valueDate().toString()));
            transaction.setAmount(BigDecimal.valueOf(t.amountMinor(), 2));
            transaction.setCurrency("KES");
            transaction.setCreditDebit(t.credit() ? CreditDebit.CR : CreditDebit.DR);
            transaction.setNarrative(t.narrative());
            transaction.setDepositorReference(t.depositorReference());
            transaction.setDepositorName(t.depositorName());
            transaction.setDepositorPhone(t.depositorPhone());
            response.getTransaction().add(transaction);
        }
        return response;
    }
}
