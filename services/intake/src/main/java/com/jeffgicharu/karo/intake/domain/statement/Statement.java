package com.jeffgicharu.karo.intake.domain.statement;

import java.util.List;

/**
 * A parsed statement file.
 *
 * @param accountNumber the account the file says it is for, when the format includes it (MT940 does)
 */
public record Statement(String accountNumber, List<StatementLine> lines) {

    public Statement {
        lines = List.copyOf(lines);
    }

    public List<StatementLine> credits() {
        return lines.stream().filter(StatementLine::isCredit).toList();
    }
}
