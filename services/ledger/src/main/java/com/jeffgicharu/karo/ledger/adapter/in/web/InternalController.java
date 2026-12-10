package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.parents.ParentView;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Calls from other Karo services. The gateway never routes these paths from outside, and they require a
 * service token as well.
 */
@RestController
@Validated
@Hidden
@PreAuthorize("hasRole('SERVICE')")
class InternalController {

    private final ParentView parents;

    InternalController(ParentView parents) {
        this.parents = parents;
    }

    /** Whether a phone number belongs to a guardian, so the gateway sends sign-in codes only to real parents. */
    @GetMapping("/internal/guardians")
    GuardianLookup guardian(@RequestParam @Pattern(regexp = "254[17]\\d{8}") String phone) {
        return parents.guardianName(phone)
                .map(name -> new GuardianLookup(true, name))
                .orElse(new GuardianLookup(false, null));
    }

    record GuardianLookup(boolean exists, String name) {}
}
