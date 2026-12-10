package com.jeffgicharu.karo.intake.adapter.in.bankfile;

import com.jeffgicharu.karo.intake.application.StatementImport;
import com.jeffgicharu.karo.security.KaroAuthentication;
import com.jeffgicharu.karo.security.KaroPrincipal;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Bank statement uploads, in CSV or MT940. Only the school's own bank accounts are accepted. */
@RestController
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
class BankStatementController {

    private final StatementImport statements;

    BankStatementController(StatementImport statements) {
        this.statements = statements;
    }

    @PostMapping(path = "/bank-statements", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    StatementImport.ImportSummary upload(
            KaroAuthentication authentication,
            @RequestParam String accountNumber,
            @RequestPart("file") MultipartFile file)
            throws IOException {
        KaroPrincipal caller = authentication.getPrincipal();
        if (file.isEmpty()) {
            throw new StatementImport.StatementRejectedException("The file is empty");
        }
        return statements.importStatement(
                caller.requireSchool(),
                accountNumber,
                file.getOriginalFilename(),
                file.getBytes(),
                caller.subject(),
                authentication.getCredentials().getTokenValue());
    }

    @GetMapping("/bank-statements")
    List<StatementImport.ImportSummary> history(KaroAuthentication authentication) {
        return statements.history(authentication.getPrincipal().requireSchool());
    }

    @ExceptionHandler(StatementImport.StatementRejectedException.class)
    ProblemDetail rejected(StatementImport.StatementRejectedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }
}
