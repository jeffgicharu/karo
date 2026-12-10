package com.jeffgicharu.karo.ledger.domain.accounting;

/** A journal entry whose debits and credits do not agree, or that is otherwise not postable. */
public class UnbalancedEntryException extends RuntimeException {

    public UnbalancedEntryException(String message) {
        super(message);
    }
}
