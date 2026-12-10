package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.exports.Exports;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lists and reports as CSV or Excel. */
@RestController
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
@Tag(name = "Exports")
class ExportController {

    private final Exports exports;

    ExportController(Exports exports) {
        this.exports = exports;
    }

    @GetMapping("/exports/{report:[a-z-]+}.{format:csv|xlsx}")
    @Operation(
            summary = "Download a list or report",
            description = "Reports: arrears, payments, students, daily-collections, term-summary, audit-log."
                    + " Filters that do not apply to a report are ignored.")
    ResponseEntity<byte[]> export(
            @AuthenticationPrincipal KaroPrincipal caller,
            @Parameter(
                            schema =
                                    @Schema(
                                            allowableValues = {
                                                "arrears",
                                                "payments",
                                                "students",
                                                "daily-collections",
                                                "term-summary",
                                                "audit-log"
                                            }))
                    @PathVariable
                    String report,
            @Parameter(schema = @Schema(allowableValues = {"csv", "xlsx"})) @PathVariable String format,
            @RequestParam(required = false) UUID classId,
            @RequestParam(required = false) Long minimumBalanceMinor,
            @RequestParam(required = false) UUID termId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String search) {
        var export = exports.export(
                caller.requireSchool(),
                Exports.Report.fromFileName(report),
                Exports.Format.fromExtension(format),
                new Exports.Criteria(classId, minimumBalanceMinor, termId, status, channel, from, to, search));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(export.contentType()))
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(export.fileName())
                                .build()
                                .toString())
                .body(export.content());
    }
}
