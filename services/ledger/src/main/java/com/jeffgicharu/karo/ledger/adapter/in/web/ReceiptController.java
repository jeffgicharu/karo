package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.receipts.Receipts;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Receipts as PDF, for the school's staff and for parents. */
@RestController
@Tag(name = "Receipts")
class ReceiptController {

    private final Receipts receipts;

    ReceiptController(Receipts receipts) {
        this.receipts = receipts;
    }

    @GetMapping("/receipts/{allocationId}")
    @PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
    @Operation(summary = "A receipt for money applied to a student, as PDF")
    ResponseEntity<byte[]> forStaff(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID allocationId) {
        return pdf(receipts.forSchool(caller.requireSchool(), allocationId));
    }

    @GetMapping("/parent/receipts/{allocationId}")
    @PreAuthorize("hasRole('PARENT')")
    @Operation(summary = "A receipt for one of the parent's own children, as PDF")
    ResponseEntity<byte[]> forParent(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID allocationId) {
        return pdf(receipts.forParent(caller.phone(), allocationId));
    }

    @GetMapping("/students/{studentId}/statement.pdf")
    @PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
    @Operation(summary = "A student's statement of account, as PDF")
    ResponseEntity<byte[]> statementForStaff(
            @AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID studentId) {
        return pdf(receipts.statementForSchool(caller.requireSchool(), studentId));
    }

    @GetMapping("/parent/children/{studentId}/statement.pdf")
    @PreAuthorize("hasRole('PARENT')")
    @Operation(summary = "One of the parent's own children's statement, as PDF")
    ResponseEntity<byte[]> statementForParent(
            @AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID studentId) {
        return pdf(receipts.statementForParent(caller.phone(), studentId));
    }

    private static ResponseEntity<byte[]> pdf(Receipts.Rendered receipt) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename(receipt.fileName())
                                .build()
                                .toString())
                .body(receipt.pdf());
    }
}
