package com.finflow.notification.messaging;

/** Contract violation (malformed JSON, missing eventId/eventType): goes straight to {@code <topic>.DLT}. */
public class NonRetryableEventException extends RuntimeException {

    public NonRetryableEventException(String message) {
        super(message);
    }

    public NonRetryableEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
