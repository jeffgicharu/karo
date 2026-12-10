package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.setup.AcademicTerm;
import com.jeffgicharu.karo.ledger.setup.FeeItem;
import com.jeffgicharu.karo.ledger.setup.FeeStructure;
import com.jeffgicharu.karo.ledger.setup.SchoolClass;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Classes, terms, fee items and fee structures for the caller's school. Amounts are in cents (KES). */
@RestController
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
@Tag(name = "School set-up")
class SetupController {

    private final SchoolSetup setup;
    private final Billing billing;

    SetupController(SchoolSetup setup, Billing billing) {
        this.setup = setup;
        this.billing = billing;
    }

    @GetMapping("/classes")
    @Operation(summary = "The school's classes and streams")
    List<ClassView> classes(@AuthenticationPrincipal KaroPrincipal caller) {
        return setup.classes(caller.requireSchool()).stream().map(ClassView::of).toList();
    }

    @GetMapping("/terms")
    @Operation(summary = "The school's terms, newest first")
    List<TermView> terms(@AuthenticationPrincipal KaroPrincipal caller) {
        return setup.terms(caller.requireSchool()).stream().map(TermView::of).toList();
    }

    @PostMapping("/terms")
    @Operation(summary = "Create a term")
    @ResponseStatus(HttpStatus.CREATED)
    TermView createTerm(@AuthenticationPrincipal KaroPrincipal caller, @Valid @RequestBody NewTerm term) {
        return TermView.of(setup.createTerm(caller.requireSchool(), term.name(), term.startsOn(), term.endsOn()));
    }

    @GetMapping("/fee-items")
    @Operation(summary = "What the school charges for: tuition, activities, optional lunch or transport")
    List<FeeItemView> feeItems(@AuthenticationPrincipal KaroPrincipal caller) {
        return setup.feeItems(caller.requireSchool()).stream()
                .map(FeeItemView::of)
                .toList();
    }

    @PostMapping("/fee-items")
    @Operation(summary = "Add a fee item", description = "Optional items are charged only to students who take them.")
    @ResponseStatus(HttpStatus.CREATED)
    FeeItemView createFeeItem(@AuthenticationPrincipal KaroPrincipal caller, @Valid @RequestBody NewFeeItem item) {
        return FeeItemView.of(setup.createFeeItem(caller.requireSchool(), item.code(), item.name(), item.optional()));
    }

    @GetMapping("/terms/{termId}/fee-structures")
    @Operation(summary = "What each class pays in a term, item by item")
    List<FeeStructureView> feeStructures(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID termId) {
        return setup.feeStructures(caller.requireSchool(), termId).stream()
                .map(FeeStructureView::of)
                .toList();
    }

    @PutMapping("/terms/{termId}/fee-structures/{classId}")
    @Operation(summary = "Set what each fee item costs for a class in a term")
    FeeStructureView setFeeStructure(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID termId,
            @PathVariable UUID classId,
            @Valid @RequestBody FeeAmounts amounts) {
        Map<UUID, Long> byItem = amounts.lines().stream()
                .collect(Collectors.toMap(FeeAmount::feeItemId, FeeAmount::amountMinor, (a, b) -> b));
        return FeeStructureView.of(setup.setFeeStructure(caller.requireSchool(), termId, classId, byItem));
    }

    @PostMapping("/terms/{termId}/invoices")
    @Operation(
            summary = "Issue the term's invoices",
            description = "Invoices every active student in each class with a fee structure. Students who already"
                    + " have this term's invoice are skipped, so the call can be repeated safely.")
    Billing.InvoiceRun issueInvoices(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID termId,
            @RequestBody(required = false) InvoiceRequest request) {
        return billing.issueTermInvoices(
                caller.requireSchool(), termId, request == null ? null : request.dueOn(), caller.subject());
    }

    /** @param dueOn when families must pay by; the day the term starts if left out */
    record InvoiceRequest(LocalDate dueOn) {}

    record ClassView(UUID id, String name, String stream, String displayName) {
        static ClassView of(SchoolClass c) {
            return new ClassView(c.id(), c.name(), c.stream(), c.displayName());
        }
    }

    record TermView(UUID id, String name, LocalDate startsOn, LocalDate endsOn) {
        static TermView of(AcademicTerm t) {
            return new TermView(t.id(), t.name(), t.startsOn(), t.endsOn());
        }
    }

    record NewTerm(
            @NotBlank @Size(max = 60) String name,
            @NotNull LocalDate startsOn,
            @NotNull LocalDate endsOn) {}

    record FeeItemView(UUID id, String code, String name, boolean optional) {
        static FeeItemView of(FeeItem f) {
            return new FeeItemView(f.id(), f.code(), f.name(), f.optional());
        }
    }

    record NewFeeItem(
            @NotBlank @Size(max = 20) @Pattern(regexp = "[A-Za-z0-9_]+") String code,

            @NotBlank @Size(max = 80) String name,
            boolean optional) {}

    record FeeAmount(
            @NotNull UUID feeItemId, @NotNull @Positive Long amountMinor) {}

    record FeeAmounts(@NotEmpty List<@Valid FeeAmount> lines) {}

    record FeeStructureView(UUID termId, UUID classId, List<FeeAmount> lines) {
        static FeeStructureView of(FeeStructure s) {
            return new FeeStructureView(
                    s.termId(),
                    s.classId(),
                    s.amounts().entrySet().stream()
                            .map(e -> new FeeAmount(e.getKey(), e.getValue()))
                            .toList());
        }
    }
}
