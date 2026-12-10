package com.jeffgicharu.karo.ledger.setup;

/** Something that does not exist in the caller's school. Reported as a 404, never as "belongs elsewhere". */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String what) {
        super(what + " not found");
    }
}
