package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.application.LedgerAccounts;
import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.billing.Statements;
import com.jeffgicharu.karo.ledger.setup.NotFoundException;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.SetupRuleException;
import com.jeffgicharu.karo.ledger.setup.StudentCsvImport;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.ledger.setup.StudentProfile;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Students, guardians, statements, charges and credits for the caller's school. Amounts are in cents (KES). */
@RestController
@Validated
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
@Tag(name = "Students")
class StudentController {

    private final StudentDirectory directory;
    private final StudentCsvImport csvImport;
    private final SchoolSetup setup;
    private final Students students;
    private final LedgerAccounts accounts;
    private final Statements statements;
    private final Billing billing;

    StudentController(
            StudentDirectory directory,
            StudentCsvImport csvImport,
            SchoolSetup setup,
            Students students,
            LedgerAccounts accounts,
            Statements statements,
            Billing billing) {
        this.directory = directory;
        this.csvImport = csvImport;
        this.setup = setup;
        this.students = students;
        this.accounts = accounts;
        this.statements = statements;
        this.billing = billing;
    }

    @GetMapping("/students")
    @Operation(summary = "Find students", description = "Searches names and admission numbers; filter by class.")
    PageView<StudentSummary> search(
            @AuthenticationPrincipal KaroPrincipal caller,
            @RequestParam(required = false) UUID classId,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        UUID school = caller.requireSchool();
        Map<UUID, String> classNames = classNames(school);
        Page<StudentProfile> result = directory.search(school, classId, q, PageRequest.of(page, size));
        return new PageView<>(
                result.getContent().stream()
                        .map(s -> new StudentSummary(
                                s.id(), s.admissionNumber(), s.fullName(), classNames.get(s.classId()), s.active()))
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements());
    }

    @PostMapping("/students")
    @Operation(summary = "Enrol a student with their guardians")
    @ResponseStatus(HttpStatus.CREATED)
    StudentDetail enrol(@AuthenticationPrincipal KaroPrincipal caller, @Valid @RequestBody NewStudent student) {
        UUID school = caller.requireSchool();
        if (directory.search(school, null, student.admissionNumber(), PageRequest.of(0, 1)).stream()
                .anyMatch(s -> s.admissionNumber()
                        .equalsIgnoreCase(student.admissionNumber().trim()))) {
            throw new SetupRuleException(
                    "A student with admission number " + student.admissionNumber() + " already exists");
        }
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        student.admissionNumber(),
                        student.fullName(),
                        student.className(),
                        student.stream(),
                        student.guardians() == null
                                ? List.of()
                                : student.guardians().stream()
                                        .map(g -> new StudentDirectory.GuardianDetails(
                                                g.fullName(), g.phone(), g.relationship(), g.smsLanguage()))
                                        .toList(),
                        student.optionalItems()));
        StudentProfile created = directory
                .search(school, null, student.admissionNumber(), PageRequest.of(0, 1))
                .getContent()
                .getFirst();
        return detail(school, created.id());
    }

    @GetMapping("/students/{studentId}")
    @Operation(summary = "A student, their guardians and what they owe")
    StudentDetail student(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID studentId) {
        return detail(caller.requireSchool(), studentId);
    }

    @PostMapping(path = "/students/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Import students and guardians from CSV",
            description = "Columns: admission_number, full_name, class, stream, guardian_name, guardian_phone,"
                    + " guardian_relationship, guardian2_name, guardian2_phone, guardian2_relationship, optional_items."
                    + " Existing admission numbers are updated. Bad rows are reported and skipped.")
    StudentCsvImport.ImportReport importCsv(
            @AuthenticationPrincipal KaroPrincipal caller, @RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new SetupRuleException("The file is empty");
        }
        try (var reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8)) {
            return csvImport.importStudents(caller.requireSchool(), reader);
        }
    }

    @GetMapping("/students/{studentId}/statement")
    @Operation(summary = "A student's statement of account: every charge, payment and credit in order")
    Statements.Statement statement(@AuthenticationPrincipal KaroPrincipal caller, @PathVariable UUID studentId) {
        return statements.forStudent(caller.requireSchool(), studentId);
    }

    @PostMapping("/students/{studentId}/charges")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Charge a one-off amount, such as a trip")
    Map<String, Long> charge(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID studentId,
            @Valid @RequestBody NewCharge charge) {
        long total = billing.charge(
                caller.requireSchool(),
                studentId,
                charge.description(),
                charge.amountMinor(),
                charge.dueOn(),
                caller.subject());
        return Map.of("amountMinor", total);
    }

    @PostMapping("/students/{studentId}/credits")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SCHOOL_ADMIN')")
    @Operation(summary = "Grant a bursary, discount or waiver", description = "Only school admins may grant credits.")
    Map<String, UUID> credit(
            @AuthenticationPrincipal KaroPrincipal caller,
            @PathVariable UUID studentId,
            @Valid @RequestBody NewCredit credit) {
        UUID id = billing.grantCredit(
                caller.requireSchool(),
                studentId,
                credit.termId(),
                credit.kind(),
                credit.description(),
                credit.amountMinor(),
                caller.subject());
        return Map.of("creditId", id);
    }

    private StudentDetail detail(UUID school, UUID studentId) {
        StudentProfile profile = directory.student(school, studentId);
        var ledgerStudent = students.findById(school, studentId).orElseThrow(() -> new NotFoundException("Student"));
        long balance = accounts.balanceOf(school, ledgerStudent.receivableAccountId());
        String className = profile.classId() == null
                ? null
                : setup.schoolClass(school, profile.classId()).displayName();
        return new StudentDetail(
                profile.id(),
                profile.admissionNumber(),
                profile.fullName(),
                profile.classId(),
                className,
                profile.active(),
                balance,
                directory.guardiansOf(school, studentId));
    }

    private Map<UUID, String> classNames(UUID school) {
        return setup.classes(school).stream()
                .collect(java.util.stream.Collectors.toMap(c -> c.id(), c -> c.displayName()));
    }

    record PageView<T>(List<T> items, int page, int size, long total) {}

    record StudentSummary(UUID id, String admissionNumber, String fullName, String className, boolean active) {}

    /** @param balanceMinor positive when fees are owed, negative when the family has paid ahead */
    record StudentDetail(
            UUID id,
            String admissionNumber,
            String fullName,
            UUID classId,
            String className,
            boolean active,
            long balanceMinor,
            List<StudentDirectory.GuardianView> guardians) {}

    record NewGuardian(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank String phone,
            @Size(max = 40) String relationship,

            @Pattern(regexp = "en|sw", message = "must be en (English) or sw (Kiswahili)")
            String smsLanguage) {}

    record NewStudent(
            @NotBlank @Size(max = 40) String admissionNumber,
            @NotBlank @Size(max = 200) String fullName,
            @Size(max = 60) String className,
            @Size(max = 40) String stream,
            List<@Valid NewGuardian> guardians,
            List<String> optionalItems) {}

    /** @param dueOn when the family must pay by; in two weeks if left out */
    record NewCharge(
            @NotBlank @Size(max = 140) String description,
            @NotNull @Positive Long amountMinor,
            java.time.LocalDate dueOn) {}

    record NewCredit(
            @NotNull Billing.CreditKind kind,
            @NotBlank @Size(max = 140) String description,
            @NotNull @Positive Long amountMinor,
            UUID termId) {}
}
