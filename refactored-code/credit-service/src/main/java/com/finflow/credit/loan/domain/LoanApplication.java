package com.finflow.credit.loan.domain;

import com.finflow.credit.scoring.EmploymentType;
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
@Table(name = "loan_applications")
public class LoanApplication {

    public enum Status { PENDING_REVIEW, APPROVED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal principal;

    @Column(name = "tenure_months", nullable = false)
    private int tenureMonths;

    @Column(nullable = false, length = 64)
    private String purpose;

    @Column(name = "monthly_income", nullable = false, precision = 19, scale = 4)
    private BigDecimal monthlyIncome;

    @Column(name = "existing_monthly_emi", nullable = false, precision = 19, scale = 4)
    private BigDecimal existingMonthlyEmi;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "employment_type", nullable = false, length = 32)
    private EmploymentType employmentType;

    @Column(name = "applicant_age", nullable = false)
    private int applicantAge;

    @Column(name = "disbursement_account_id", nullable = false, length = 64)
    private String disbursementAccountId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "credit_score_id", nullable = false)
    private Long creditScoreId;

    @Column(nullable = false)
    private int score;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal foir;

    @Column(name = "offered_rate", nullable = false, precision = 9, scale = 6)
    private BigDecimal offeredRate;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal emi;

    @Column(name = "decision_reason", length = 255)
    private String decisionReason;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "loan_id")
    private Long loanId;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LoanApplication() {
    }

    public LoanApplication(Long customerUserId, BigDecimal principal, int tenureMonths, String purpose,
                           BigDecimal monthlyIncome, BigDecimal existingMonthlyEmi, EmploymentType employmentType,
                           int applicantAge, String disbursementAccountId, String currency, Long creditScoreId,
                           int score, BigDecimal foir, BigDecimal offeredRate, BigDecimal emi, Status status,
                           String decisionReason, Instant now) {
        this.customerUserId = customerUserId;
        this.principal = principal;
        this.tenureMonths = tenureMonths;
        this.purpose = purpose;
        this.monthlyIncome = monthlyIncome;
        this.existingMonthlyEmi = existingMonthlyEmi;
        this.employmentType = employmentType;
        this.applicantAge = applicantAge;
        this.disbursementAccountId = disbursementAccountId;
        this.currency = currency;
        this.creditScoreId = creditScoreId;
        this.score = score;
        this.foir = foir;
        this.offeredRate = offeredRate;
        this.emi = emi;
        this.status = status;
        this.decisionReason = decisionReason;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(Long loanId, Long reviewer, Instant now) {
        this.status = Status.APPROVED;
        this.loanId = loanId;
        this.decisionReason = "APPROVED_BY_EMPLOYEE";
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(String reason, Long reviewer, Instant now) {
        this.status = Status.REJECTED;
        this.decisionReason = reason;
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Status getStatus() {
        return status;
    }

    public BigDecimal getPrincipal() {
        return principal;
    }

    public int getTenureMonths() {
        return tenureMonths;
    }

    public String getPurpose() {
        return purpose;
    }

    public String getDisbursementAccountId() {
        return disbursementAccountId;
    }

    public String getCurrency() {
        return currency;
    }

    public int getScore() {
        return score;
    }

    public BigDecimal getFoir() {
        return foir;
    }

    public BigDecimal getOfferedRate() {
        return offeredRate;
    }

    public BigDecimal getEmi() {
        return emi;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Long getLoanId() {
        return loanId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
