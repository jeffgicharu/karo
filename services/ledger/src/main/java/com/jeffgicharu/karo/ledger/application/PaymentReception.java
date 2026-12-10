package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.EntryType;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.matching.AccountReferences;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import com.jeffgicharu.karo.ledger.domain.school.CollectionAccount;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import com.jeffgicharu.karo.messaging.ProcessedEvents;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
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
 *   <li>If the payer's reference is a student's admission number, the money is applied to that student
 *       straight away. Otherwise the payment waits in the review queue.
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
    private final Students students;
    private final Payments payments;
    private final LedgerAccounts accounts;
    private final Journal journal;
    private final PaymentAllocator allocator;
    private final MeterRegistry meters;

    public PaymentReception(
            ProcessedEvents processedEvents,
            Schools schools,
            Students students,
            Payments payments,
            LedgerAccounts accounts,
            Journal journal,
            PaymentAllocator allocator,
            MeterRegistry meters) {
        this.processedEvents = processedEvents;
        this.schools = schools;
        this.students = students;
        this.payments = payments;
        this.accounts = accounts;
        this.journal = journal;
        this.allocator = allocator;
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

        String key = AccountReferences.normalise(payment.accountReference());
        var student = key.isEmpty()
                ? Optional.<com.jeffgicharu.karo.ledger.domain.student.Student>empty()
                : students.findByAdmissionKey(schoolId, key);
        if (student.isEmpty()) {
            count("unmatched");
            return;
        }
        allocator.allocate(new PaymentAllocator.AllocationRequest(
                schoolId,
                payment.paymentId(),
                student.get().id(),
                payment.amountMinor(),
                AllocationMethod.EXACT_REFERENCE,
                BigDecimal.ONE,
                "The payer's reference \"" + payment.accountReference() + "\" is this student's admission number",
                MATCHER));
        count("matched");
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
