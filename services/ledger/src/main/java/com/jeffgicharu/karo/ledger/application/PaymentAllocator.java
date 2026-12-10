package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import com.jeffgicharu.karo.ledger.billing.DocumentNumbers;
import com.jeffgicharu.karo.ledger.domain.accounting.ChartOfAccounts;
import com.jeffgicharu.karo.ledger.domain.accounting.EntryType;
import com.jeffgicharu.karo.ledger.domain.accounting.JournalEntryDraft;
import com.jeffgicharu.karo.ledger.domain.accounting.PostingLine;
import com.jeffgicharu.karo.ledger.domain.payment.AllocationMethod;
import com.jeffgicharu.karo.ledger.domain.student.Student;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies received money to a student. Every allocation, automatic or manual, goes through here: it moves
 * the amount from unapplied receipts to the student's account, records who decided and why, gives it the
 * school's next receipt number, and announces it so the family gets a receipt.
 */
@Service
public class PaymentAllocator {

    static final String RECEIPT_PREFIX = "RCT";

    private final Payments payments;
    private final Students students;
    private final LedgerAccounts accounts;
    private final Journal journal;
    private final DocumentNumbers numbers;
    private final AccountEvents events;
    private final AuditTrail audit;

    public PaymentAllocator(
            Payments payments,
            Students students,
            LedgerAccounts accounts,
            Journal journal,
            DocumentNumbers numbers,
            AccountEvents events,
            AuditTrail audit) {
        this.payments = payments;
        this.students = students;
        this.accounts = accounts;
        this.journal = journal;
        this.numbers = numbers;
        this.events = events;
        this.audit = audit;
    }

    /**
     * @throws AllocationRejectedException if the payment or student is not in the school, or the amount is
     *     more than what is left on the payment
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public UUID allocate(AllocationRequest request) {
        var payment = payments.lockForAllocation(request.schoolId(), request.paymentId())
                .orElseThrow(() -> new AllocationRejectedException("No such payment in this school"));
        Student student = students.findById(request.schoolId(), request.studentId())
                .orElseThrow(() -> new AllocationRejectedException("No such student in this school"));
        if (request.amountMinor() <= 0) {
            throw new AllocationRejectedException("Allocation amount must be positive");
        }
        if (request.amountMinor() > payment.unallocatedMinor()) {
            throw new AllocationRejectedException("Only " + payment.unallocatedMinor()
                    + " minor units of this payment are left to allocate, not " + request.amountMinor());
        }

        UUID unapplied = accounts.idOf(request.schoolId(), ChartOfAccounts.UNAPPLIED_RECEIPTS);
        UUID entryId = journal.post(new JournalEntryDraft(
                request.schoolId(),
                EntryType.ALLOCATION,
                "Payment " + payment.externalReference() + " applied to " + student.admissionNumber(),
                payment.paidAt(),
                request.decidedBy(),
                "PAYMENT",
                payment.id(),
                List.of(
                        PostingLine.debit(unapplied, request.amountMinor()),
                        PostingLine.credit(student.receivableAccountId(), request.amountMinor()))));

        UUID allocationId = UUID.randomUUID();
        String receiptNumber = numbers.next(request.schoolId(), RECEIPT_PREFIX);
        payments.recordAllocation(new Payments.Allocation(
                allocationId,
                request.schoolId(),
                payment.id(),
                student.id(),
                request.amountMinor(),
                request.method(),
                request.confidence(),
                request.reason(),
                request.decidedBy(),
                entryId,
                receiptNumber));
        events.paymentAllocated(request.schoolId(), allocationId);
        audit.record(
                request.schoolId(),
                AuditAction.PAYMENT_ALLOCATED,
                "PAYMENT",
                payment.id(),
                AuditTrail.kes(request.amountMinor()) + " of payment " + payment.externalReference() + " applied to "
                        + student.fullName() + " (" + student.admissionNumber() + "), receipt " + receiptNumber,
                java.util.Map.of(
                        "allocationId", allocationId,
                        "studentId", student.id(),
                        "method", request.method().name(),
                        "reason", request.reason()),
                request.decidedBy());
        return allocationId;
    }

    /**
     * @param confidence between 0 and 1; null for manual decisions
     * @param reason a sentence a bursar or auditor can read, saying why this student
     */
    public record AllocationRequest(
            UUID schoolId,
            UUID paymentId,
            UUID studentId,
            long amountMinor,
            AllocationMethod method,
            BigDecimal confidence,
            String reason,
            String decidedBy) {}
}
