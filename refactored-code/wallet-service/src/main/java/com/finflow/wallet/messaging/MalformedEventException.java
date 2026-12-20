package com.finflow.wallet.messaging;

/** Non-retryable: the record can never be processed, so it goes straight to the DLT. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
