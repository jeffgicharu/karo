package com.jeffgicharu.karo.intake.domain.statement;

import java.time.LocalDate;
import java.util.Objects;

/**
 * One transaction on a bank statement.
 *
 * @param amountMinor always positive; the direction says which way the money went
 * @param bankReference the bank's own transaction reference, when the statement has one
 * @param customerReference the reference the depositor gave, when the format separates it from the narrative
 * @param narrative the free text describing the transaction
 */
public record StatementLine(
        LocalDate valueDate,
        long amountMinor,
        Direction direction,
        String bankReference,
        String customerReference,
        String narrative) {

    public StatementLine {
        Objects.requireNonNull(valueDate, "valueDate");
        Objects.requireNonNull(direction, "direction");
        if (amountMinor <= 0) {
            throw new StatementFormatException("Statement amounts must be positive, got " + amountMinor);
        }
        narrative = narrative == null ? "" : narrative.strip();
        bankReference = blankToNull(bankReference);
        customerReference = blankToNull(customerReference);
    }

    public boolean isCredit() {
        return direction == Direction.CREDIT;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || value.equalsIgnoreCase("NONREF") ? null : value.strip();
    }

    public enum Direction {
        CREDIT,
        DEBIT
    }
}
