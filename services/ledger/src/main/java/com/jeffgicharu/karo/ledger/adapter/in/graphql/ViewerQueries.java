package com.jeffgicharu.karo.ledger.adapter.in.graphql;

import com.jeffgicharu.karo.ledger.billing.Statements;
import com.jeffgicharu.karo.ledger.parents.ParentView;
import com.jeffgicharu.karo.ledger.reports.Reports;
import com.jeffgicharu.karo.security.KaroPrincipal;
import com.jeffgicharu.karo.security.Role;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;

/** Who is signed in, and the parent portal's reads, scoped by the verified phone number in the sign-in. */
@Controller
class ViewerQueries {

    private final Reports reports;
    private final ParentView parents;
    private final Statements statements;

    ViewerQueries(Reports reports, ParentView parents, Statements statements) {
        this.reports = reports;
        this.parents = parents;
        this.statements = statements;
    }

    @QueryMapping
    @PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN', 'PARENT')")
    Viewer viewer(@AuthenticationPrincipal KaroPrincipal caller) {
        String school = caller.role() == Role.PARENT ? null : reports.schoolName(caller.requireSchool());
        String name = caller.displayName() != null ? caller.displayName() : caller.subject();
        return new Viewer(name, caller.role().name(), school);
    }

    @QueryMapping
    @PreAuthorize("hasRole('PARENT')")
    List<ParentView.Child> myChildren(@AuthenticationPrincipal KaroPrincipal caller) {
        return parents.children(caller.phone());
    }

    @QueryMapping
    @PreAuthorize("hasRole('PARENT')")
    ChildDetail myChild(@AuthenticationPrincipal KaroPrincipal caller, @Argument UUID id) {
        return parents.children(caller.phone()).stream()
                .filter(child -> child.studentId().equals(id))
                .findFirst()
                .map(child -> new ChildDetail(
                        child,
                        statements.forStudent(child.schoolId(), id).lines(),
                        reports.receipts(child.schoolId(), id)))
                .orElse(null);
    }

    record Viewer(String name, String role, String schoolName) {}

    record ChildDetail(ParentView.Child child, List<Statements.Line> statement, List<Reports.ReceiptRow> receipts) {}
}
