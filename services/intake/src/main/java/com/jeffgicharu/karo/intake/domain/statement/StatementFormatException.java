package com.jeffgicharu.karo.intake.domain.statement;

/** A statement file that cannot be read. The message says where and why, for the bursar to fix. */
public class StatementFormatException extends RuntimeException {

    public StatementFormatException(String message) {
        super(message);
    }
}
