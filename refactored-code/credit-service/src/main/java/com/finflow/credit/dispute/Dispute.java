package com.finflow.credit.dispute;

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

/** OPEN (provisional DISPUTE_CREDIT posted) → RESOLVED_WON (credit kept) | RESOLVED_LOST (DISPUTE_REVERSAL posted). */
@Entity
@Table(name = "disputes")
public class Dispute {

    public enum Status { OPEN, RESOLVED_WON, RESOLVED_LOST }

    public enum Outcome { WON, LOST }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "card_transaction_id", nullable = false)
    private Long cardTransactionId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 255)
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "credit_transaction_id")
    private Long creditTransactionId;

    @Column(name = "reversal_transaction_id")
    private Long reversalTransactionId;

    @Column(name = "resolution_note", length = 255)
    private String resolutionNote;

    @Column(name = "resolved_by")
    private Long resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Dispute() {
    }

    public Dispute(Long cardAccountId, Long cardTransactionId, Long customerUserId, BigDecimal amount, String currency,
                   String reason, Instant now) {
        this.cardAccountId = cardAccountId;
        this.cardTransactionId = cardTransactionId;
        this.customerUserId = customerUserId;
        this.amount = amount;
        this.currency = currency;
        this.reason = reason;
        this.status = Status.OPEN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void provisionalCredit(Long transactionId, Instant now) {
        this.creditTransactionId = transactionId;
        this.updatedAt = now;
    }

    public void resolveWon(String note, Long employee, Instant now) {
        this.status = Status.RESOLVED_WON;
        resolved(note, employee, now);
    }

    public void resolveLost(Long reversalTransactionId, String note, Long employee, Instant now) {
        this.status = Status.RESOLVED_LOST;
        this.reversalTransactionId = reversalTransactionId;
        resolved(note, employee, now);
    }

    private void resolved(String note, Long employee, Instant now) {
        this.resolutionNote = note;
        this.resolvedBy = employee;
        this.resolvedAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCardAccountId() {
        return cardAccountId;
    }

    public Long getCardTransactionId() {
        return cardTransactionId;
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

    public String getReason() {
        return reason;
    }

    public Status getStatus() {
        return status;
    }

    public Long getCreditTransactionId() {
        return creditTransactionId;
    }

    public Long getReversalTransactionId() {
        return reversalTransactionId;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
