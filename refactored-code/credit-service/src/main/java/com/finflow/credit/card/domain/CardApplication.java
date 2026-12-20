package com.finflow.credit.card.domain;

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
@Table(name = "card_applications")
public class CardApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private CardApplicationStatus status;

    @Column(name = "annual_income", nullable = false, precision = 19, scale = 4)
    private BigDecimal annualIncome;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "employment_type", nullable = false, length = 32)
    private EmploymentType employmentType;

    @Column(name = "applicant_age", nullable = false)
    private int applicantAge;

    @Column(name = "existing_monthly_obligations", nullable = false, precision = 19, scale = 4)
    private BigDecimal existingMonthlyObligations;

    @Column(name = "requested_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal requestedLimit;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "credit_score_id", nullable = false)
    private Long creditScoreId;

    @Column(nullable = false)
    private int score;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "product_tier", length = 16)
    private ProductTier productTier;

    @Column(name = "approved_limit", precision = 19, scale = 4)
    private BigDecimal approvedLimit;

    @Column(precision = 9, scale = 6)
    private BigDecimal apr;

    @Column(name = "decision_reason", length = 255)
    private String decisionReason;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "card_account_id")
    private Long cardAccountId;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardApplication() {
    }

    public CardApplication(Long customerUserId, BigDecimal annualIncome, EmploymentType employmentType, int applicantAge,
                           BigDecimal existingMonthlyObligations, BigDecimal requestedLimit, String currency,
                           Long creditScoreId, int score, CardDecisionPolicy.CardDecision decision, Instant now) {
        this.customerUserId = customerUserId;
        this.annualIncome = annualIncome;
        this.employmentType = employmentType;
        this.applicantAge = applicantAge;
        this.existingMonthlyObligations = existingMonthlyObligations;
        this.requestedLimit = requestedLimit;
        this.currency = currency;
        this.creditScoreId = creditScoreId;
        this.score = score;
        this.status = decision.status();
        this.productTier = decision.tier();
        this.approvedLimit = decision.limit();
        this.apr = decision.apr();
        this.decisionReason = decision.reason();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(ProductTier tier, BigDecimal limit, Long reviewer, Instant now) {
        this.status = CardApplicationStatus.APPROVED;
        this.productTier = tier;
        this.approvedLimit = limit;
        this.apr = tier.apr();
        this.decisionReason = "APPROVED_BY_EMPLOYEE";
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void reject(String reason, Long reviewer, Instant now) {
        this.status = CardApplicationStatus.REJECTED;
        this.decisionReason = reason;
        this.reviewedBy = reviewer;
        this.reviewedAt = now;
        this.updatedAt = now;
    }

    public void linkAccount(Long cardAccountId, Instant now) {
        this.cardAccountId = cardAccountId;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public CardApplicationStatus getStatus() {
        return status;
    }

    public BigDecimal getAnnualIncome() {
        return annualIncome;
    }

    public EmploymentType getEmploymentType() {
        return employmentType;
    }

    public BigDecimal getRequestedLimit() {
        return requestedLimit;
    }

    public String getCurrency() {
        return currency;
    }

    public int getScore() {
        return score;
    }

    public ProductTier getProductTier() {
        return productTier;
    }

    public BigDecimal getApprovedLimit() {
        return approvedLimit;
    }

    public BigDecimal getApr() {
        return apr;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public Long getReviewedBy() {
        return reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Long getCardAccountId() {
        return cardAccountId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
