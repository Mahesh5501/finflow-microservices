package com.finflow.banking.messaging;

/** Poison message: not retried, routed straight to {@code <topic>.DLT}. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
