package com.finflow.wallet.wallet.domain;

import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Ledger account row in {@code wallet_accounts}: either a customer wallet (credit-normal liability,
 * one per user per currency) or a platform {@link SystemAccount}. The balance only changes through
 * {@link #applyPosting(Direction, BigDecimal)}, called by the ledger while it holds a row lock.
 */
@Entity
@Table(
        name = "wallet_accounts",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_wallet_accounts_user_currency", columnNames = {"user_id", "currency"}),
                @UniqueConstraint(name = "uk_wallet_accounts_system_currency", columnNames = {"system_code", "currency"})
        }
)
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 16)
    private AccountType accountType;

    @Enumerated(EnumType.STRING)
    @Column(name = "system_code", length = 32)
    private SystemAccount systemCode;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "normal_side", nullable = false, length = 6)
    private Direction normalSide;

    @Column(name = "allow_negative", nullable = false)
    private boolean allowNegative;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private WalletStatus status;

    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Column(name = "customer_status", length = 32)
    private String customerStatus;

    @Column(name = "frozen_reason", length = 255)
    private String frozenReason;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Wallet() {
    }

    public static Wallet customer(Long userId, String currency, String customerStatus) {
        Wallet a = new Wallet();
        a.accountType = AccountType.CUSTOMER;
        a.userId = userId;
        a.currency = currency;
        a.normalSide = Direction.CREDIT;
        a.allowNegative = false;
        a.status = WalletStatus.ACTIVE;
        a.balance = Money.zero();
        a.customerStatus = customerStatus;
        a.createdAt = Money.now();
        a.updatedAt = a.createdAt;
        return a;
    }

    public static Wallet system(SystemAccount code, String currency) {
        Wallet a = new Wallet();
        a.accountType = AccountType.SYSTEM;
        a.systemCode = code;
        a.currency = currency;
        a.normalSide = code.normalSide();
        a.allowNegative = true;
        a.status = WalletStatus.ACTIVE;
        a.balance = Money.zero();
        a.createdAt = Money.now();
        a.updatedAt = a.createdAt;
        return a;
    }

    /**
     * Applies one posting and returns the new balance. Customer debits require ACTIVE (freeze blocks debits);
     * credits are allowed on FROZEN wallets (refunds, saga compensation) but never on CLOSED ones.
     */
    public BigDecimal applyPosting(Direction direction, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Posting amount must be > 0");
        }
        if (accountType == AccountType.CUSTOMER) {
            if (direction == Direction.DEBIT && status != WalletStatus.ACTIVE) {
                throw ApiException.conflict(status == WalletStatus.FROZEN ? "WALLET_FROZEN" : "WALLET_NOT_ACTIVE",
                        "Wallet " + id + " cannot be debited: status=" + status);
            }
            if (direction == Direction.CREDIT && status == WalletStatus.CLOSED) {
                throw ApiException.conflict("WALLET_NOT_ACTIVE", "Wallet " + id + " is CLOSED");
            }
        }
        BigDecimal normalized = Money.of(amount);
        BigDecimal next = direction == normalSide ? balance.add(normalized) : balance.subtract(normalized);
        if (!allowNegative && next.signum() < 0) {
            throw ApiException.unprocessable("INSUFFICIENT_BALANCE",
                    "Insufficient balance in wallet " + id + ". available=" + balance + ", requested=" + normalized);
        }
        this.balance = next;
        this.updatedAt = Money.now();
        return next;
    }

    /** @return true when the status actually changed */
    public boolean freeze(String reason) {
        requireCustomer();
        if (status == WalletStatus.CLOSED) {
            throw ApiException.conflict("WALLET_NOT_ACTIVE", "Closed wallet cannot be frozen");
        }
        if (status == WalletStatus.FROZEN) {
            return false;
        }
        status = WalletStatus.FROZEN;
        frozenReason = reason;
        updatedAt = Money.now();
        return true;
    }

    /** @return true when the status actually changed */
    public boolean unfreeze() {
        requireCustomer();
        if (status == WalletStatus.CLOSED) {
            throw ApiException.conflict("WALLET_NOT_ACTIVE", "Closed wallet cannot be unfrozen");
        }
        if (status == WalletStatus.ACTIVE) {
            return false;
        }
        status = WalletStatus.ACTIVE;
        frozenReason = null;
        updatedAt = Money.now();
        return true;
    }

    public void close() {
        requireCustomer();
        if (status == WalletStatus.CLOSED) {
            return;
        }
        if (balance.signum() != 0) {
            throw ApiException.unprocessable("WALLET_BALANCE_NOT_ZERO", "Wallet balance must be zero before close");
        }
        status = WalletStatus.CLOSED;
        updatedAt = Money.now();
    }

    public void recordCustomerStatus(String newCustomerStatus) {
        if (newCustomerStatus != null && !newCustomerStatus.equals(this.customerStatus)) {
            this.customerStatus = newCustomerStatus;
            this.updatedAt = Money.now();
        }
    }

    public boolean isCustomer() {
        return accountType == AccountType.CUSTOMER;
    }

    private void requireCustomer() {
        if (accountType != AccountType.CUSTOMER) {
            throw ApiException.badRequest("System accounts cannot change status");
        }
    }

    public Long getId() {
        return id;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public SystemAccount getSystemCode() {
        return systemCode;
    }

    public Long getUserId() {
        return userId;
    }

    public String getCurrency() {
        return currency;
    }

    public Direction getNormalSide() {
        return normalSide;
    }

    public boolean isAllowNegative() {
        return allowNegative;
    }

    public WalletStatus getStatus() {
        return status;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getCustomerStatus() {
        return customerStatus;
    }

    public String getFrozenReason() {
        return frozenReason;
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
}
