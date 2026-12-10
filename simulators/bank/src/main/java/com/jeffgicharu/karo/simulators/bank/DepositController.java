package com.jeffgicharu.karo.simulators.bank;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Makes a deposit at the simulated bank, as a parent paying at a branch would. Used by the demo's traffic
 * generator and by tests; reachable only on the private network.
 */
@RestController
class DepositController {

    private final TransactionStore store;

    DepositController(TransactionStore store) {
        this.store = store;
    }

    @PostMapping("/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    BankTransaction deposit(@Valid @RequestBody Deposit deposit) {
        return store.deposit(
                deposit.accountNumber(),
                deposit.amountMinor(),
                deposit.narrative(),
                deposit.depositorReference(),
                deposit.depositorName(),
                deposit.depositorPhone());
    }

    record Deposit(
            @NotBlank @Pattern(regexp = "[0-9]{10,14}") String accountNumber,
            @Positive long amountMinor,
            @NotBlank @Size(max = 140) String narrative,
            @Size(max = 35) String depositorReference,
            @Size(max = 70) String depositorName,
            @Pattern(regexp = "254[17][0-9]{8}") String depositorPhone) {}
}
