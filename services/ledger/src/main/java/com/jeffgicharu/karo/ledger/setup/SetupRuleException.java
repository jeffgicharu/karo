package com.jeffgicharu.karo.ledger.setup;

/** A set-up change that breaks a rule, such as a term that ends before it starts. Reported as a 400. */
public class SetupRuleException extends RuntimeException {

    public SetupRuleException(String message) {
        super(message);
    }
}
