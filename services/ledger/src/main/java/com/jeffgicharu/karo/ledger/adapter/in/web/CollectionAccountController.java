package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.application.Schools;
import com.jeffgicharu.karo.ledger.domain.school.CollectionChannel;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The paybills and bank accounts a school collects fees into. Payments into them are that school's. */
@RestController
@Tag(name = "School set-up")
class CollectionAccountController {

    private final Schools schools;
    private final SchoolOnboarding onboarding;

    CollectionAccountController(Schools schools, SchoolOnboarding onboarding) {
        this.schools = schools;
        this.onboarding = onboarding;
    }

    @GetMapping("/collection-accounts")
    @Operation(summary = "The paybills and bank accounts the school collects fees into")
    @PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
    List<Schools.AccountView> accounts(@AuthenticationPrincipal KaroPrincipal caller) {
        return schools.collectionAccounts(caller.requireSchool());
    }

    @PostMapping("/collection-accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SCHOOL_ADMIN')")
    @Operation(
            summary = "Add a paybill or bank account",
            description = "An account number can belong to only one school; adding one that another school has fails.")
    Schools.AccountView add(@AuthenticationPrincipal KaroPrincipal caller, @Valid @RequestBody NewAccount account) {
        var school = caller.requireSchool();
        String number = account.accountNumber().replaceAll("\\s", "");
        var id = account.channel() == CollectionChannel.MPESA_PAYBILL
                ? onboarding.addPaybill(school, number)
                : onboarding.addBankAccount(school, number, account.label());
        return schools.collectionAccounts(school).stream()
                .filter(a -> a.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    record NewAccount(
            @NotNull CollectionChannel channel,
            @NotBlank @Pattern(regexp = "[0-9 ]{5,20}") String accountNumber,
            @Size(max = 60) String label) {}
}
