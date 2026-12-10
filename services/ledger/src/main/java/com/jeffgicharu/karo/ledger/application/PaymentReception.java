package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.EntryType;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.school.CollectionAccount;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import com.jeffgicharu.karo.ledger.review.PaymentMatching;
import com.jeffgicharu.karo.messaging.ProcessedEvents;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Brings a payment from intake into the school's ledger.
 *
 * <ol>
 *   <li>The collection account it was paid into decides the school. Unknown accounts are parked for the
 *       platform operator.
 *   <li>A receipt entry puts the money in the school's books as unapplied.
 *   <li>The matching rules look for the student. If they are sure, the money is applied straight away;
 *       otherwise the payment waits in the review queue with ranked suggestions.
 * </ol>
 *
 * Everything happens in one transaction together with claiming the event, so a redelivered event changes
 * nothing.
 */
@Service
public class PaymentReception {

    static final String CONSUMER = "ledger.payment-reception";
    static final String MATCHER = "system:matching";

    private static final Logger log = LoggerFactory.getLogger(PaymentReception.class);

    private final ProcessedEvents processedEvents;
    private final Schools schools;
    private final Payments payments;
    private final LedgerAccounts accounts;
    private final Journal journal;
    private final PaymentMatching matching;
    private final MeterRegistry meters;

    public PaymentReception(
            ProcessedEvents processedEvents,
            Schools schools,
            Payments payments,
            LedgerAccounts accounts,
            Journal journal,
            PaymentMatching matching,
            MeterRegistry meters) {
        this.processedEvents = processedEvents;
        this.schools = schools;
        this.payments = payments;
        this.accounts = accounts;
        this.journal = journal;
        this.matching = matching;
        this.meters = meters;
    }

    @Transactional
    public void receive(UUID eventId, PaymentReceived payment) {
        if (!processedEvents.claim(CONSUMER, eventId)) {
            log.debug("Event {} already applied", eventId);
            return;
        }
        Optional<CollectionAccount> account =
                schools.findCollectionAccount(CollectionChannel.of(payment.channel()), payment.collectionAccount());
        if (account.isEmpty()) {
            payments.recordUnrouted(payment);
            count("unrouted");
            log.warn(
                    "Payment {} went to {} account {}, which no school has registered",
                    payment.externalReference(),
                    payment.channel(),
                    payment.collectionAccount());
            return;
        }
        UUID schoolId = account.get().schoolId();
        if (!payments.recordForSchool(schoolId, payment)) {
            count("duplicate");
            return;
        }
        postReceipt(schoolId, account.get(), payment);

        boolean applied = matching.match(schoolId, payment);
        count(applied ? "matched" : "unmatched");
    }

    private void postReceipt(UUID schoolId, CollectionAccount account, PaymentReceived payment) {
        UUID collection = accounts.idOf(schoolId, account.channel().ledgerAccount());
        UUID unapplied = accounts.idOf(schoolId, ChartOfAccounts.UNAPPLIED_RECEIPTS);
        journal.post(new JournalEntryDraft(
                schoolId,
                EntryType.RECEIPT,
                describe(payment),
                payment.paidAt(),
                MATCHER,
                "PAYMENT",
                payment.paymentId(),
                List.of(
                        PostingLine.debit(collection, payment.amountMinor()),
                        PostingLine.credit(unapplied, payment.amountMinor()))));
    }

    private static String describe(PaymentReceived payment) {
        String source = switch (payment.channel()) {
            case MPESA_C2B -> "M-Pesa payment ";
            case BANK_FILE, BANK_FEED -> "Bank deposit ";
        };
        String from = payment.payerName() == null ? "" : " from " + payment.payerName();
        return source + payment.externalReference() + from;
    }

    private void count(String outcome) {
        meters.counter("karo.ledger.payments.received", "outcome", outcome).increment();
    }
}
