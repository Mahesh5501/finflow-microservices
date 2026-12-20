package com.finflow.credit.loan.domain;

import com.finflow.credit.common.Money;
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
@Table(name = "loan_repayments")
public class LoanRepayment {

    public enum Type { EMI, PREPAYMENT }

    public enum Status { PENDING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "repayment_type", nullable = false, length = 16)
    private Type repaymentType;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "source_account_id", nullable = false, length = 64)
    private String sourceAccountId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "bank_request_id", length = 36)
    private String bankRequestId;

    @Column(name = "principal_applied", nullable = false, precision = 19, scale = 4)
    private BigDecimal principalApplied;

    @Column(name = "interest_applied", nullable = false, precision = 19, scale = 4)
    private BigDecimal interestApplied;

    @Column(name = "penalty_applied", nullable = false, precision = 19, scale = 4)
    private BigDecimal penaltyApplied;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LoanRepayment() {
    }

    public LoanRepayment(Long loanId, Long customerUserId, Type type, BigDecimal amount, String currency,
                         String sourceAccountId, Instant now) {
        this.loanId = loanId;
        this.customerUserId = customerUserId;
        this.repaymentType = type;
        this.amount = amount;
        this.currency = currency;
        this.sourceAccountId = sourceAccountId;
        this.status = Status.PENDING;
        this.principalApplied = Money.ZERO;
        this.interestApplied = Money.ZERO;
        this.penaltyApplied = Money.ZERO;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void attachBankRequest(String requestId, Instant now) {
        this.bankRequestId = requestId;
        this.updatedAt = now;
    }

    public void complete(BigDecimal principal, BigDecimal interest, BigDecimal penalty, Instant now) {
        this.status = Status.COMPLETED;
        this.principalApplied = Money.of(principal);
        this.interestApplied = Money.of(interest);
        this.penaltyApplied = Money.of(penalty);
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

    public Long getLoanId() {
        return loanId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Type getRepaymentType() {
        return repaymentType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getSourceAccountId() {
        return sourceAccountId;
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

    public BigDecimal getPrincipalApplied() {
        return principalApplied;
    }

    public BigDecimal getInterestApplied() {
        return interestApplied;
    }

    public BigDecimal getPenaltyApplied() {
        return penaltyApplied;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
