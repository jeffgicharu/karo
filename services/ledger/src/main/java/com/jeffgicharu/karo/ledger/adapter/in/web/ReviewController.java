package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Payments that need a person: the review queue and the decisions a bursar can make. Amounts are in cents. */
@RestController
@Validated
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
@Tag(name = "Review queue")
class ReviewController {

    /** Head teachers see every decision; the bursar makes them. */
    static final String BURSAR_ONLY = "hasRole('BURSAR')";

    private final ReviewQueue queue;

    ReviewController(ReviewQueue queue) {
        this.queue = queue;
    }

    @GetMapping("/review-queue")
    @Operation(summary = "Payments waiting for a decision, newest first, with suggestions")
    ReviewQueue.QueuePage queue(
            @AuthenticationPrincipal KaroPrincipal caller,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return queue.queue(caller.requireSchool(), page, size);
    }

    @GetMapping("/payments/{paymentId}")
    @Operation(summary = "A payment with its allocations and every decision made about it")
    ReviewQueue.PaymentDetail payment(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID paymentId) {
        return queue.payment(caller.requireSchool(), paymentId);
    }

    @PostMapping("/payments/{paymentId}/allocations")
    @PreAuthorize(BURSAR_ONLY)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "Apply a payment to one student or split it",
            description = "Pass suggestionId when accepting a suggestion, so the decision is recorded as such.")
    ReviewQueue.PaymentDetail allocate(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID paymentId,
            @Valid @RequestBody AllocationDecision decision) {
        queue.allocate(
                caller.requireSchool(),
                paymentId,
                decision.shares().stream()
                        .map(s -> new ReviewQueue.Share(s.studentId(), s.amountMinor()))
                        .toList(),
                decision.reason(),
                decision.suggestionId(),
                caller.subject());
        return queue.payment(caller.requireSchool(), paymentId);
    }

    @PostMapping("/payments/{paymentId}/refund-request")
    @PreAuthorize(BURSAR_ONLY)
    @Operation(summary = "Flag what is left of a payment for the school to refund")
    ReviewQueue.PaymentDetail requestRefund(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID paymentId,
            @Valid @RequestBody Reason reason) {
        queue.requestRefund(caller.requireSchool(), paymentId, reason.reason(), caller.subject());
        return queue.payment(caller.requireSchool(), paymentId);
    }

    @PostMapping("/payments/{paymentId}/refund")
    @PreAuthorize(BURSAR_ONLY)
    @Operation(
            summary = "Record that the school has paid back a payment flagged for refund",
            description = "Karo does not move money: the school reverses the M-Pesa payment or pays it back from"
                    + " its bank, then records the reference here. This closes the payment.")
    ReviewQueue.PaymentDetail recordRefund(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID paymentId,
            @Valid @RequestBody RefundPaid refund) {
        queue.recordRefund(
                caller.requireSchool(),
                paymentId,
                refund.reference(),
                refund.paidOn(),
                refund.note(),
                caller.subject());
        return queue.payment(caller.requireSchool(), paymentId);
    }

    @PostMapping("/payments/{paymentId}/suggestions/{suggestionId}/dismissal")
    @Operation(summary = "Dismiss a suggestion that is wrong, with the reason")
    @PreAuthorize(BURSAR_ONLY)
    ReviewQueue.PaymentDetail dismiss(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID paymentId,
            @PathVariable UUID suggestionId,
            @Valid @RequestBody Reason reason) {
        queue.dismissSuggestion(caller.requireSchool(), paymentId, suggestionId, reason.reason(), caller.subject());
        return queue.payment(caller.requireSchool(), paymentId);
    }

    @PostMapping("/allocations/{allocationId}/reversal")
    @PreAuthorize(BURSAR_ONLY)
    @Operation(summary = "Undo an allocation made in error; the payment returns to the queue")
    void reverse(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID allocationId,
            @Valid @RequestBody Reason reason) {
        queue.reverseAllocation(caller.requireSchool(), allocationId, reason.reason(), caller.subject());
    }

    record ShareRequest(
            @NotNull UUID studentId, @NotNull @Positive Long amountMinor) {}

    record AllocationDecision(
            @NotEmpty @Size(max = 10) List<@Valid ShareRequest> shares,
            @NotBlank @Size(max = 280) String reason,
            UUID suggestionId) {}

    record Reason(@NotBlank @Size(max = 280) String reason) {}

    /**
     * @param reference the M-Pesa reversal's transaction code, or the bank's reference for the transfer
     * @param paidOn the day the money went back
     */
    record RefundPaid(
            @NotBlank @Size(max = 40) String reference,
            @jakarta.validation.constraints.NotNull java.time.LocalDate paidOn,
            @Size(max = 280) String note) {}
}
