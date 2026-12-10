package com.jeffgicharu.karo.ledger.application;

/** An allocation that would break the ledger's rules; nothing is changed. */
public class AllocationRejectedException extends RuntimeException {

    public AllocationRejectedException(String message) {
        super(message);
    }
}
