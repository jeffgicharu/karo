package com.jeffgicharu.karo.simulators.bank;

import java.time.LocalDate;

/**
 * A transaction on an account at the simulated bank.
 *
 * @param sequence strictly increasing per bank, the cursor feed clients poll with
 * @param amountMinor positive; {@code credit} says the direction
 */
public record BankTransaction(
        long sequence,
        String transactionId,
        String accountNumber,
        LocalDate valueDate,
        long amountMinor,
        boolean credit,
        String narrative,
        String depositorReference,
        String depositorName,
        String depositorPhone) {}
