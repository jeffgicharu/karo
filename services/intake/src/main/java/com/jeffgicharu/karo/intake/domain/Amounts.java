package com.jeffgicharu.karo.intake.domain;

import java.math.BigDecimal;

/** Converts decimal amounts as providers send them ("1500", "1500.00") into minor units. */
public final class Amounts {

    private Amounts() {}

    /**
     * @throws InvalidPaymentException if the text is not a number or has more than two decimal places
     */
    public static long toMinorUnits(String decimal) {
        if (decimal == null || decimal.isBlank()) {
            throw new InvalidPaymentException("Amount is missing");
        }
        try {
            return new BigDecimal(decimal.trim().replace(",", ""))
                    .movePointRight(2)
                    .longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new InvalidPaymentException("Not a valid amount: " + decimal);
        }
    }
}
