package com.finflow.commerce.integration.event;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;

/**
 * Transactional outbox for commerce domain events. The row stores the fully serialized blueprint envelope,
 * written in the same transaction as the business change; {@link DomainEventOutboxRelay} publishes it.
 * Distinct from {@code payment_outbox}, which tracks wallet settlement work.
 */
@Entity
@Table(name = "domain_event_outbox")
public class DomainEventOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 36)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "aggregate_type", nullable = false, length = 32)
    private String aggregateType;

    @Column(name = "aggregate_key", nullable = false, length = 64)
    private String aggregateKey;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private DomainEventOutboxStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected DomainEventOutbox() {
    }

    public DomainEventOutbox(
            String eventId,
            String eventType,
            String aggregateType,
            String aggregateKey,
            String correlationId,
            String payload
    ) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.aggregateType = aggregateType;
        this.aggregateKey = aggregateKey;
        this.correlationId = correlationId;
        this.payload = payload;
        this.status = DomainEventOutboxStatus.PENDING;
        this.attempts = 0;
        this.createdAt = Instant.now();
        this.nextAttemptAt = this.createdAt;
    }

    public void markPublished() {
        this.status = DomainEventOutboxStatus.PUBLISHED;
        this.publishedAt = Instant.now();
        this.lastError = null;
        this.attempts++;
    }

    public void markFailed(String error) {
        this.status = DomainEventOutboxStatus.FAILED;
        this.attempts++;
        this.lastError = truncate(error);
    }

    public void markPendingForRetry(String error, Duration backoff) {
        this.status = DomainEventOutboxStatus.PENDING;
        this.attempts++;
        this.lastError = truncate(error);
        this.nextAttemptAt = Instant.now().plus(backoff);
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 500 ? error : error.substring(0, 500);
    }

    public Long getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateKey() {
        return aggregateKey;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getPayload() {
        return payload;
    }

    public DomainEventOutboxStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
