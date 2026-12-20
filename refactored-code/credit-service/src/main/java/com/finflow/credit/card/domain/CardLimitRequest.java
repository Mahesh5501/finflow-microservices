package com.finflow.credit.card.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "card_limit_requests")
public class CardLimitRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "current_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal currentLimit;

    @Column(name = "requested_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal requestedLimit;

    @Column(name = "approved_limit", precision = 19, scale = 4)
    private BigDecimal approvedLimit;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private LimitRequestStatus status;

    @Column(length = 255)
    private String reason;

    @Column(name = "decision_note", length = 255)
    private String decisionNote;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardLimitRequest() {
    }

    public CardLimitRequest(Long cardAccountId, Long customerUserId, BigDecimal currentLimit, BigDecimal requestedLimit,
                            String reason, Instant now) {
        this.cardAccountId = cardAccountId;
        this.customerUserId = customerUserId;
        this.currentLimit = currentLimit;
        this.requestedLimit = requestedLimit;
        this.reason = reason;
        this.status = LimitRequestStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(BigDecimal approved, String note, Long reviewer, Instant now) {
        this.status = LimitRequestStatus.APPROVED;
        this.approvedLimit = approved;
        this.decisionNote = note;
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(String note, Long reviewer, Instant now) {
        this.status = LimitRequestStatus.REJECTED;
        this.decisionNote = note;
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCardAccountId() {
        return cardAccountId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public BigDecimal getCurrentLimit() {
        return currentLimit;
    }

    public BigDecimal getRequestedLimit() {
        return requestedLimit;
    }

    public BigDecimal getApprovedLimit() {
        return approvedLimit;
    }

    public LimitRequestStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
