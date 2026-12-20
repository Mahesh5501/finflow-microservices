package com.finflow.credit.scoring;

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

/** Persisted bureau pull (simulated) — explains every automated credit decision. */
@Entity
@Table(name = "credit_scores")
public class CreditScoreRecord {

    public enum Purpose { CARD_APPLICATION, LOAN_APPLICATION }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private Purpose purpose;

    @Column(nullable = false)
    private int score;

    @Column(name = "annual_income", nullable = false, precision = 19, scale = 4)
    private BigDecimal annualIncome;

    @Column(name = "monthly_obligations", nullable = false, precision = 19, scale = 4)
    private BigDecimal monthlyObligations;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal foir;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "employment_type", nullable = false, length = 32)
    private EmploymentType employmentType;

    @Column(name = "applicant_age", nullable = false)
    private int applicantAge;

    @Column(name = "model_version", nullable = false, length = 32)
    private String modelVersion;

    @Column(nullable = false, length = 255)
    private String breakdown;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CreditScoreRecord() {
    }

    public CreditScoreRecord(Long customerUserId, Purpose purpose, CreditScoringEngine.ScoringInput input,
                             CreditScoringEngine.ScoreResult result, Instant createdAt) {
        this.customerUserId = customerUserId;
        this.purpose = purpose;
        this.score = result.score();
        this.annualIncome = input.annualIncome();
        this.monthlyObligations = input.monthlyObligations();
        this.foir = result.foir();
        this.employmentType = input.employmentType();
        this.applicantAge = input.age();
        this.modelVersion = CreditScoringEngine.MODEL_VERSION;
        this.breakdown = result.breakdown();
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public int getScore() {
        return score;
    }

    public BigDecimal getFoir() {
        return foir;
    }

    public String getBreakdown() {
        return breakdown;
    }
}
