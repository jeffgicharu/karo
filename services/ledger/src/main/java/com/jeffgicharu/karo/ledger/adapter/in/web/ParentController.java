package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.billing.Statements;
import com.jeffgicharu.karo.ledger.parents.ParentView;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The parent portal's data. Scoped by the verified phone number in the caller's token, never by a parameter. */
@RestController
@PreAuthorize("hasRole('PARENT')")
@Tag(name = "Parents")
class ParentController {

    private final ParentView parents;

    ParentController(ParentView parents) {
        this.parents = parents;
    }

    @GetMapping("/parent/children")
    @Operation(summary = "The signed-in parent's children, with what each owes")
    List<ParentView.Child> children(@AuthenticationPrincipal KaroPrincipal caller) {
        return parents.children(caller.phone());
    }

    @GetMapping("/parent/children/{studentId}/statement")
    @Operation(summary = "One of the parent's own children's statement of account")
    Statements.Statement statement(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID studentId) {
        return parents.statement(caller.phone(), studentId);
    }
}
