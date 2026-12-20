package com.finflow.credit.billing.domain;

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

/** Card bill payment from a core-banking account: PENDING → COMPLETED | FAILED via the banking saga. */
@Entity
@Table(name = "card_payments")
public class CardPayment {

    public enum Type { MINIMUM, FULL, CUSTOM }

    public enum Status { PENDING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "statement_id")
    private Long statementId;

    @Column(name = "source_account_id", nullable = false, length = 64)
    private String sourceAccountId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "payment_type", nullable = false, length = 16)
    private Type paymentType;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "bank_request_id", length = 36)
    private String bankRequestId;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardPayment() {
    }

    public CardPayment(Long cardAccountId, Long customerUserId, Long statementId, String sourceAccountId, Type type,
                       BigDecimal amount, String currency, Instant now) {
        this.cardAccountId = cardAccountId;
        this.customerUserId = customerUserId;
        this.statementId = statementId;
        this.sourceAccountId = sourceAccountId;
        this.paymentType = type;
        this.amount = amount;
        this.currency = currency;
        this.status = Status.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void attachBankRequest(String requestId, Instant now) {
        this.bankRequestId = requestId;
        this.updatedAt = now;
    }

    public void complete(Instant now) {
        this.status = Status.COMPLETED;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void fail(String reason, Instant now) {
        this.status = Status.FAILED;
        this.failureReason = reason;
        this.completedAt = now;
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

    public Long getStatementId() {
        return statementId;
    }

    public String getSourceAccountId() {
        return sourceAccountId;
    }

    public Type getPaymentType() {
        return paymentType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Status getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getBankRequestId() {
        return bankRequestId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
