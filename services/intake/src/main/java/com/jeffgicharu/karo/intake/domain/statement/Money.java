package com.jeffgicharu.karo.intake.domain.statement;

import java.math.BigDecimal;

/** Reads statement amounts written as "15,000.00", "15000.00" or, in MT940, "15000,00". */
final class Money {

    private Money() {}

    static long minorUnits(String text, boolean commaIsDecimal) {
        if (text == null || text.isBlank()) {
            throw new StatementFormatException("Missing amount");
        }
        String cleaned = text.strip().replace(" ", "");
        cleaned = commaIsDecimal ? cleaned.replace(".", "").replace(',', '.') : cleaned.replace(",", "");
        if (cleaned.endsWith(".")) {
            cleaned = cleaned + "00";
        }
        try {
            return new BigDecimal(cleaned).movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new StatementFormatException("Not an amount: " + text);
        }
    }
}
