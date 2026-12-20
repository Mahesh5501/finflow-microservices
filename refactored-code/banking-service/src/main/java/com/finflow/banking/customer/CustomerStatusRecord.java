package com.finflow.banking.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Local projection of identity's customer status (fed by identity.customer.status-changed). */
@Entity
@Table(name = "customer_status")
public class CustomerStatusRecord {

    @Id
    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "source_event_id", nullable = false, length = 64)
    private String sourceEventId;

    @Column(name = "event_occurred_at", nullable = false)
    private Instant eventOccurredAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerStatusRecord() {
    }

    public CustomerStatusRecord(Long customerUserId, String status, String sourceEventId, Instant eventOccurredAt,
                                Instant updatedAt) {
        this.customerUserId = customerUserId;
        this.status = status;
        this.sourceEventId = sourceEventId;
        this.eventOccurredAt = eventOccurredAt;
        this.updatedAt = updatedAt;
    }

    /** Applies the change unless it is older than the state already stored (out-of-order delivery). */
    public boolean apply(String newStatus, String eventId, Instant occurredAt, Instant now) {
        if (occurredAt.isBefore(eventOccurredAt)) {
            return false;
        }
        this.status = newStatus;
        this.sourceEventId = eventId;
        this.eventOccurredAt = occurredAt;
        this.updatedAt = now;
        return true;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getStatus() {
        return status;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public Instant getEventOccurredAt() {
        return eventOccurredAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
