package com.finflow.notification.notification.channel;

/** Transient or provider failure during channel delivery. Messages must not contain PII. */
public class DeliveryException extends Exception {

    public DeliveryException(String message) {
        super(message);
    }

    public DeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
