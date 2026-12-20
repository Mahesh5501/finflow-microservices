package com.finflow.credit.billing.domain;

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

@Entity
@Table(name = "billing_statements")
public class BillingStatement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "statement_date", nullable = false)
    private LocalDate statementDate;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "opening_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal openingBalance;

    @Column(name = "payments_credits", nullable = false, precision = 19, scale = 4)
    private BigDecimal paymentsCredits;

    @Column(name = "purchases_debits", nullable = false, precision = 19, scale = 4)
    private BigDecimal purchasesDebits;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal fees;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal interest;

    @Column(name = "closing_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal closingBalance;

    @Column(name = "total_due", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalDue;

    @Column(name = "minimum_due", nullable = false, precision = 19, scale = 4)
    private BigDecimal minimumDue;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal paidAmount;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private StatementStatus status;

    @Column(name = "late_fee_charged_at")
    private Instant lateFeeChargedAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BillingStatement() {
    }

    public BillingStatement(Long cardAccountId, Long customerUserId, String currency, LocalDate statementDate,
                            LocalDate periodStart, BigDecimal openingBalance, BigDecimal paymentsCredits,
                            BigDecimal purchasesDebits, BigDecimal fees, BigDecimal interest, BigDecimal minimumDue,
                            LocalDate dueDate, Instant now) {
        this.cardAccountId = cardAccountId;
        this.customerUserId = customerUserId;
        this.currency = currency;
        this.statementDate = statementDate;
        this.periodStart = periodStart;
        this.periodEnd = statementDate;
        this.openingBalance = Money.of(openingBalance);
        this.paymentsCredits = Money.of(paymentsCredits);
        this.purchasesDebits = Money.of(purchasesDebits);
        this.fees = Money.of(fees);
        this.interest = Money.of(interest);
        this.closingBalance = Money.of(openingBalance.subtract(paymentsCredits).add(purchasesDebits).add(fees).add(interest));
        this.totalDue = Money.max(closingBalance, Money.ZERO);
        this.minimumDue = Money.of(minimumDue);
        this.dueDate = dueDate;
        this.paidAmount = Money.ZERO;
        this.status = totalDue.signum() == 0 ? StatementStatus.PAID_FULL : StatementStatus.OPEN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void applyPayment(BigDecimal amount, Instant now) {
        paidAmount = Money.of(paidAmount.add(amount));
        if (paidAmount.compareTo(totalDue) >= 0) {
            status = StatementStatus.PAID_FULL;
        } else if (paidAmount.compareTo(minimumDue) >= 0 && status != StatementStatus.OVERDUE) {
            status = StatementStatus.PAID_MIN;
        }
        updatedAt = now;
    }

    public void markLateFeeCharged(Instant now) {
        status = StatementStatus.OVERDUE;
        lateFeeChargedAt = now;
        updatedAt = now;
    }

    public boolean paidInFull() {
        return paidAmount.compareTo(totalDue) >= 0;
    }

    public BigDecimal minimumOutstanding() {
        return Money.max(Money.of(minimumDue.subtract(paidAmount)), Money.ZERO);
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

    public LocalDate getStatementDate() {
        return statementDate;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public BigDecimal getPaymentsCredits() {
        return paymentsCredits;
    }

    public BigDecimal getPurchasesDebits() {
        return purchasesDebits;
    }

    public BigDecimal getFees() {
        return fees;
    }

    public BigDecimal getInterest() {
        return interest;
    }

    public BigDecimal getClosingBalance() {
        return closingBalance;
    }

    public BigDecimal getTotalDue() {
        return totalDue;
    }

    public BigDecimal getMinimumDue() {
        return minimumDue;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public BigDecimal getPaidAmount() {
        return paidAmount;
    }

    public StatementStatus getStatus() {
        return status;
    }

    public Instant getLateFeeChargedAt() {
        return lateFeeChargedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
