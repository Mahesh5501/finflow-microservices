package com.finflow.banking.saga;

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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Business-level dedupe for banking.commands, keyed by (request_type, sagaId/requestId). A re-published command
 * (new eventId, same sagaId) re-emits the stored reply instead of posting again.
 */
@Entity
@Table(name = "saga_requests")
public class SagaRequest {

    public enum Status { COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "request_type", nullable = false, length = 32)
    private SagaType requestType;

    @Column(name = "request_id", nullable = false, length = 64)
    private String requestId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private Status status;

    @Column(name = "account_ref", length = 32)
    private String accountRef;

    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Column(name = "amount", precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", columnDefinition = "char(3)")
    private String currency;

    @Column(name = "journal_id", length = 36)
    private String journalId;

    @Column(name = "failure_reason", length = 64)
    private String failureReason;

    @Column(name = "reply_event_type", nullable = false, length = 80)
    private String replyEventType;

    @Column(name = "reply_payload", nullable = false, columnDefinition = "mediumtext")
    private String replyPayload;

    @Column(name = "source_event_id", nullable = false, length = 64)
    private String sourceEventId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SagaRequest() {
    }

    public SagaRequest(SagaType requestType, String requestId, Status status, String accountRef, Long customerUserId,
                       BigDecimal amount, String currency, String journalId, String failureReason,
                       String replyEventType, String replyPayload, String sourceEventId, Instant now) {
        this.requestType = requestType;
        this.requestId = requestId;
        this.status = status;
        this.accountRef = accountRef;
        this.customerUserId = customerUserId;
        this.amount = amount;
        this.currency = currency;
        this.journalId = journalId;
        this.failureReason = failureReason;
        this.replyEventType = replyEventType;
        this.replyPayload = replyPayload;
        this.sourceEventId = sourceEventId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public SagaType getRequestType() {
        return requestType;
    }

    public String getRequestId() {
        return requestId;
    }

    public Status getStatus() {
        return status;
    }

    public String getAccountRef() {
        return accountRef;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getJournalId() {
        return journalId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getReplyEventType() {
        return replyEventType;
    }

    public String getReplyPayload() {
        return replyPayload;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
