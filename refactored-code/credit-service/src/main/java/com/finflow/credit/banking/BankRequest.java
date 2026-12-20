package com.finflow.credit.banking;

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

/** An outstanding banking.commands saga step, correlated with the reply by {@code requestId}. */
@Entity
@Table(name = "bank_requests")
public class BankRequest {

    public enum CommandType { CREDIT_DEBIT, CREDIT_DISBURSEMENT }

    public enum ReferenceType { CARD_PAYMENT, LOAN_REPAYMENT, LOAN_DISBURSEMENT }

    public enum Status { PENDING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, length = 36)
    private String requestId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "command_type", nullable = false, length = 32)
    private CommandType commandType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "reference_type", nullable = false, length = 32)
    private ReferenceType referenceType;

    @Column(name = "reference_id", nullable = false)
    private Long referenceId;

    @Column(name = "account_id", nullable = false, length = 64)
    private String accountId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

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

    @Column(name = "publish_count", nullable = false)
    private int publishCount;

    @Column(name = "last_published_at")
    private Instant lastPublishedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BankRequest() {
    }

    public BankRequest(String requestId, CommandType commandType, ReferenceType referenceType, Long referenceId,
                       String accountId, Long customerUserId, BigDecimal amount, String currency, Instant now) {
        this.requestId = requestId;
        this.commandType = commandType;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.accountId = accountId;
        this.customerUserId = customerUserId;
        this.amount = amount;
        this.currency = currency;
        this.status = Status.PENDING;
        this.publishCount = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markPublished(Instant now) {
        this.publishCount++;
        this.lastPublishedAt = now;
        this.updatedAt = now;
    }

    public void complete(Instant now) {
        this.status = Status.COMPLETED;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void fail(String reason, Instant now) {
        this.status = Status.FAILED;
        this.failureReason = reason == null ? "UNKNOWN" : (reason.length() > 255 ? reason.substring(0, 255) : reason);
        this.completedAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getRequestId() {
        return requestId;
    }

    public CommandType getCommandType() {
        return commandType;
    }

    public ReferenceType getReferenceType() {
        return referenceType;
    }

    public Long getReferenceId() {
        return referenceId;
    }

    public String getAccountId() {
        return accountId;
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

    public Status getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public int getPublishCount() {
        return publishCount;
    }
}
