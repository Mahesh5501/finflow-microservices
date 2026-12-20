package com.finflow.commerce.integration.event;

/**
 * Publication state for a durable domain-event outbox row.
 */
public enum DomainEventOutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
