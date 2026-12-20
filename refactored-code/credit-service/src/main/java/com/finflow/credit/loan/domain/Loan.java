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
import java.time.LocalDate;

/** DISBURSEMENT_PENDING → ACTIVE ⇄ OVERDUE → CLOSED; DISBURSEMENT_PENDING → DISBURSEMENT_FAILED. */
@Entity
@Table(name = "loans")
public class Loan {

    public enum Status { DISBURSEMENT_PENDING, DISBURSEMENT_FAILED, ACTIVE, OVERDUE, CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal principal;

    @Column(name = "annual_rate", nullable = false, precision = 9, scale = 6)
    private BigDecimal annualRate;

    @Column(name = "tenure_months", nullable = false)
    private int tenureMonths;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal emi;

    @Column(name = "outstanding_principal", nullable = false, precision = 19, scale = 4)
    private BigDecimal outstandingPrincipal;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "disbursement_account_id", nullable = false, length = 64)
    private String disbursementAccountId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private Status status;

    @Column(name = "bank_request_id", length = 36)
    private String bankRequestId;

    @Column(name = "disbursed_on")
    private LocalDate disbursedOn;

    @Column(name = "first_due_date")
    private LocalDate firstDueDate;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Loan() {
    }

    public Loan(Long applicationId, Long customerUserId, BigDecimal principal, BigDecimal annualRate, int tenureMonths,
                BigDecimal emi, String currency, String disbursementAccountId, Instant now) {
        this.applicationId = applicationId;
        this.customerUserId = customerUserId;
        this.principal = Money.of(principal);
        this.annualRate = annualRate;
        this.tenureMonths = tenureMonths;
        this.emi = Money.of(emi);
        this.outstandingPrincipal = Money.ZERO;
        this.currency = currency;
        this.disbursementAccountId = disbursementAccountId;
        this.status = Status.DISBURSEMENT_PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void attachBankRequest(String requestId, Instant now) {
        this.bankRequestId = requestId;
        this.updatedAt = now;
    }

    public void disbursed(LocalDate on, LocalDate firstDue, Instant now) {
        this.status = Status.ACTIVE;
        this.disbursedOn = on;
        this.firstDueDate = firstDue;
        this.outstandingPrincipal = principal;
        this.updatedAt = now;
    }

    public void disbursementFailed(String reason, Instant now) {
        this.status = Status.DISBURSEMENT_FAILED;
        this.failureReason = reason;
        this.updatedAt = now;
    }

    public void reducePrincipal(BigDecimal amount, Instant now) {
        this.outstandingPrincipal = Money.max(Money.of(outstandingPrincipal.subtract(amount)), Money.ZERO);
        this.updatedAt = now;
    }

    public void reschedule(BigDecimal newEmi, Instant now) {
        this.emi = Money.of(newEmi);
        this.updatedAt = now;
    }

    public void markOverdue(Instant now) {
        if (status == Status.ACTIVE) {
            this.status = Status.OVERDUE;
            this.updatedAt = now;
        }
    }

    public void markCurrent(Instant now) {
        if (status == Status.OVERDUE) {
            this.status = Status.ACTIVE;
            this.updatedAt = now;
        }
    }

    public void close(LocalDate on, Instant now) {
        this.status = Status.CLOSED;
        this.closedOn = on;
        this.updatedAt = now;
    }

    public boolean isRepayable() {
        return status == Status.ACTIVE || status == Status.OVERDUE;
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public BigDecimal getPrincipal() {
        return principal;
    }

    public BigDecimal getAnnualRate() {
        return annualRate;
    }

    public int getTenureMonths() {
        return tenureMonths;
    }

    public BigDecimal getEmi() {
        return emi;
    }

    public BigDecimal getOutstandingPrincipal() {
        return outstandingPrincipal;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDisbursementAccountId() {
        return disbursementAccountId;
    }

    public Status getStatus() {
        return status;
    }

    public String getBankRequestId() {
        return bankRequestId;
    }

    public LocalDate getDisbursedOn() {
        return disbursedOn;
    }

    public LocalDate getFirstDueDate() {
        return firstDueDate;
    }

    public LocalDate getClosedOn() {
        return closedOn;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
