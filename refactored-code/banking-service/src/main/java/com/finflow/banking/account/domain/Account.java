package com.finflow.banking.account.domain;

import com.finflow.banking.common.Money;
import com.finflow.banking.ledger.domain.Direction;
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
import java.time.temporal.ChronoUnit;

/**
 * Customer (SAVINGS/CURRENT) or general-ledger account. Balances are kept in the account's normal side:
 * a posting on the normal side increases the balance, the opposite side decreases it.
 * {@code available = ledger - active holds}.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, unique = true, length = 20)
    private String accountNumber;

    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 16)
    private AccountType type;

    @Column(name = "gl_code", length = 40)
    private String glCode;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "normal_balance", nullable = false, length = 6)
    private Direction normalBalance;

    @Column(name = "currency", nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private AccountStatus status;

    @Column(name = "status_reason")
    private String statusReason;

    @Column(name = "ledger_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal ledgerBalance;

    @Column(name = "available_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal availableBalance;

    @Column(name = "minimum_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal minimumBalance;

    @Column(name = "overdraft_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal overdraftLimit;

    @Column(name = "daily_withdrawal_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal dailyWithdrawalLimit;

    @Column(name = "daily_transfer_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal dailyTransferLimit;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected Account() {
    }

    public static Account openCustomerAccount(String accountNumber, Long customerUserId, AccountType type,
                                              String currency, BigDecimal minimumBalance, BigDecimal overdraftLimit,
                                              BigDecimal dailyWithdrawalLimit, BigDecimal dailyTransferLimit,
                                              Instant now) {
        if (type == AccountType.GL) {
            throw new IllegalArgumentException("GL accounts are seeded, not opened");
        }
        Account account = new Account();
        account.accountNumber = accountNumber;
        account.customerUserId = customerUserId;
        account.type = type;
        account.normalBalance = Direction.CREDIT;
        account.currency = currency;
        account.status = AccountStatus.ACTIVE;
        account.ledgerBalance = Money.ZERO;
        account.availableBalance = Money.ZERO;
        account.minimumBalance = Money.of(minimumBalance);
        account.overdraftLimit = type == AccountType.CURRENT ? Money.of(overdraftLimit) : Money.ZERO;
        account.dailyWithdrawalLimit = Money.of(dailyWithdrawalLimit);
        account.dailyTransferLimit = Money.of(dailyTransferLimit);
        Instant ts = now.truncatedTo(ChronoUnit.MILLIS);
        account.createdAt = ts;
        account.updatedAt = ts;
        return account;
    }

    /** Applies one posting and returns the new ledger balance (recorded as {@code balance_after}). */
    public BigDecimal applyPosting(Direction direction, BigDecimal amount, Instant now) {
        BigDecimal delta = signedDelta(direction, amount);
        ledgerBalance = Money.of(ledgerBalance.add(delta));
        availableBalance = Money.of(availableBalance.add(delta));
        updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
        return ledgerBalance;
    }

    public BigDecimal signedDelta(Direction direction, BigDecimal amount) {
        return direction == normalBalance ? amount : amount.negate();
    }

    public void placeHold(BigDecimal amount, Instant now) {
        availableBalance = Money.of(availableBalance.subtract(amount));
        updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public void releaseHold(BigDecimal amount, Instant now) {
        availableBalance = Money.of(availableBalance.add(amount));
        updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public void changeStatus(AccountStatus newStatus, String reason, Instant now) {
        this.status = newStatus;
        this.statusReason = reason;
        this.updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
        if (newStatus == AccountStatus.CLOSED) {
            this.closedAt = this.updatedAt;
        }
    }

    public void updateLimits(BigDecimal minimumBalance, BigDecimal overdraftLimit, BigDecimal dailyWithdrawalLimit,
                             BigDecimal dailyTransferLimit, Instant now) {
        if (minimumBalance != null) {
            this.minimumBalance = Money.of(minimumBalance);
        }
        if (overdraftLimit != null) {
            if (type != AccountType.CURRENT && overdraftLimit.signum() > 0) {
                throw new IllegalArgumentException("Overdraft is only available on CURRENT accounts");
            }
            this.overdraftLimit = Money.of(overdraftLimit);
        }
        if (dailyWithdrawalLimit != null) {
            this.dailyWithdrawalLimit = Money.of(dailyWithdrawalLimit);
        }
        if (dailyTransferLimit != null) {
            this.dailyTransferLimit = Money.of(dailyTransferLimit);
        }
        this.updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public boolean isGl() {
        return type == AccountType.GL;
    }

    public boolean isCustomerAccount() {
        return type == AccountType.SAVINGS || type == AccountType.CURRENT;
    }

    public boolean isOwnedBy(Long userId) {
        return customerUserId != null && customerUserId.equals(userId);
    }

    public Long getId() {
        return id;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public AccountType getType() {
        return type;
    }

    public String getGlCode() {
        return glCode;
    }

    public Direction getNormalBalance() {
        return normalBalance;
    }

    public String getCurrency() {
        return currency;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public BigDecimal getLedgerBalance() {
        return ledgerBalance;
    }

    public BigDecimal getAvailableBalance() {
        return availableBalance;
    }

    public BigDecimal getMinimumBalance() {
        return minimumBalance;
    }

    public BigDecimal getOverdraftLimit() {
        return overdraftLimit;
    }

    public BigDecimal getDailyWithdrawalLimit() {
        return dailyWithdrawalLimit;
    }

    public BigDecimal getDailyTransferLimit() {
        return dailyTransferLimit;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }
}
