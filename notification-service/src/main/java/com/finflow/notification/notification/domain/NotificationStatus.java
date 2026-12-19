package com.finflow.notification.notification.domain;

/**
 * Delivery lifecycle: PENDING -> SENT, or PENDING -> FAILED (retry with backoff) -> SENT | DEAD.
 * DEAD -> PENDING only via the admin retry endpoint.
 */
public enum NotificationStatus {
    /** Persisted; first delivery attempt not yet made. */
    PENDING,
    /** Channel accepted the message (IN_APP rows are SENT on creation). */
    SENT,
    /** Transient delivery failure; eligible for retry at next_attempt_at. */
    FAILED,
    /** Retries exhausted; needs operator attention. */
    DEAD
}
