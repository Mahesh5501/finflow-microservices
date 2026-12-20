package com.finflow.credit.card.domain;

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

/**
 * Revolving credit line. Invariants: {@code outstanding = billed + unbilled} and
 * {@code availableCredit = creditLimit - outstanding}. Mutated only under a pessimistic row lock.
 */
@Entity
@Table(name = "card_accounts")
public class CardAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "product_tier", nullable = false, length = 16)
    private ProductTier productTier;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "credit_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal creditLimit;

    @Column(name = "available_credit", nullable = false, precision = 19, scale = 4)
    private BigDecimal availableCredit;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal outstanding;

    @Column(name = "billed_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal billedBalance;

    @Column(name = "unbilled_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal unbilledBalance;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal apr;

    @Column(name = "cycle_day", nullable = false)
    private int cycleDay;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private CardAccountStatus status;

    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;

    @Column(name = "last_statement_date")
    private LocalDate lastStatementDate;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardAccount() {
    }

    public CardAccount(Long customerUserId, Long applicationId, ProductTier tier, String currency, BigDecimal creditLimit,
                       LocalDate openedOn, Instant now) {
        this.customerUserId = customerUserId;
        this.applicationId = applicationId;
        this.productTier = tier;
        this.currency = currency;
        this.creditLimit = Money.of(creditLimit);
        this.availableCredit = Money.of(creditLimit);
        this.outstanding = Money.ZERO;
        this.billedBalance = Money.ZERO;
        this.unbilledBalance = Money.ZERO;
        this.apr = tier.apr();
        this.cycleDay = Math.min(openedOn.getDayOfMonth(), 28);
        this.status = CardAccountStatus.ISSUED;
        this.openedOn = openedOn;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Purchase / interest / fee / dispute reversal: increases what is owed. */
    public void debit(BigDecimal amount, Instant now) {
        outstanding = Money.of(outstanding.add(amount));
        unbilledBalance = Money.of(unbilledBalance.add(amount));
        recompute(now);
    }

    /** Refund / provisional dispute credit: reduces the current cycle first. */
    public void credit(BigDecimal amount, Instant now) {
        outstanding = Money.of(outstanding.subtract(amount));
        unbilledBalance = Money.of(unbilledBalance.subtract(amount));
        recompute(now);
    }

    /** Payment: settles the billed (statement) balance first, then unbilled spend. */
    public void applyPayment(BigDecimal amount, Instant now) {
        BigDecimal toBilled = Money.min(Money.max(billedBalance, Money.ZERO), amount);
        billedBalance = Money.of(billedBalance.subtract(toBilled));
        unbilledBalance = Money.of(unbilledBalance.subtract(amount.subtract(toBilled)));
        outstanding = Money.of(outstanding.subtract(amount));
        recompute(now);
    }

    /** Statement cut: {@code billed} becomes the statement closing balance, the rest stays unbilled. */
    public void onStatement(BigDecimal closingBalance, LocalDate statementDate, Instant now) {
        billedBalance = Money.of(Money.max(closingBalance, Money.ZERO));
        unbilledBalance = Money.of(outstanding.subtract(billedBalance));
        lastStatementDate = statementDate;
        updatedAt = now;
    }

    public void changeLimit(BigDecimal newLimit, Instant now) {
        creditLimit = Money.of(newLimit);
        recompute(now);
    }

    public boolean canSpend(BigDecimal amount) {
        return availableCredit.compareTo(amount) >= 0;
    }

    public void activate(Instant now) {
        if (status == CardAccountStatus.ISSUED) {
            status = CardAccountStatus.ACTIVE;
            updatedAt = now;
        }
    }

    private void recompute(Instant now) {
        availableCredit = Money.of(creditLimit.subtract(outstanding));
        updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public ProductTier getProductTier() {
        return productTier;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getCreditLimit() {
        return creditLimit;
    }

    public BigDecimal getAvailableCredit() {
        return availableCredit;
    }

    public BigDecimal getOutstanding() {
        return outstanding;
    }

    public BigDecimal getBilledBalance() {
        return billedBalance;
    }

    public BigDecimal getUnbilledBalance() {
        return unbilledBalance;
    }

    public BigDecimal getApr() {
        return apr;
    }

    public int getCycleDay() {
        return cycleDay;
    }

    public CardAccountStatus getStatus() {
        return status;
    }

    public LocalDate getOpenedOn() {
        return openedOn;
    }

    public LocalDate getLastStatementDate() {
        return lastStatementDate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
