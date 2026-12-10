package com.jeffgicharu.karo.messaging;

/** An event that can never be processed, however often it is retried. Sent straight to the dead-letter topic. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
