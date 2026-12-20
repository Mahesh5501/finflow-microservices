package com.finflow.wallet.merchant;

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

/** Merchant payment captured from a wallet; unique per {@code orderId}. Refunds are capped at the captured amount. */
@Entity
@Table(name = "wallet_payments", uniqueConstraints = @UniqueConstraint(name = "uk_wallet_payments_order", columnNames = "order_id"))
public class WalletPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "order_id", nullable = false, length = 64)
    private String orderId;

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "merchant_org_id")
    private Long merchantOrgId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "refunded_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal refundedAmount;

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private PaymentStatus status;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "capture_journal_id", nullable = false)
    private Long captureJournalId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WalletPayment() {
    }

    public WalletPayment(
            String orderId,
            Long walletId,
            Long customerUserId,
            Long merchantOrgId,
            BigDecimal amount,
            String currency,
            String description,
            Long captureJournalId
    ) {
        this.orderId = orderId;
        this.walletId = walletId;
        this.customerUserId = customerUserId;
        this.merchantOrgId = merchantOrgId;
        this.amount = Money.of(amount);
        this.refundedAmount = Money.zero();
        this.currency = currency;
        this.status = PaymentStatus.CAPTURED;
        this.description = description;
        this.captureJournalId = captureJournalId;
        this.createdAt = Money.now();
        this.updatedAt = createdAt;
    }

    public BigDecimal refundable() {
        return amount.subtract(refundedAmount);
    }

    /** Full or partial refund; total refunded may never exceed the captured amount. */
    public void applyRefund(BigDecimal refund) {
        BigDecimal value = Money.of(refund);
        if (value.signum() <= 0) {
            throw ApiException.badRequest("INVALID_AMOUNT", "Refund amount must be greater than zero");
        }
        if (value.compareTo(refundable()) > 0) {
            throw ApiException.unprocessable("REFUND_EXCEEDS_CAPTURED",
                    "Refund " + value + " exceeds refundable amount " + refundable());
        }
        refundedAmount = refundedAmount.add(value);
        status = refundedAmount.compareTo(amount) == 0 ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
        updatedAt = Money.now();
    }

    public Long getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public Long getWalletId() {
        return walletId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Long getMerchantOrgId() {
        return merchantOrgId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public Long getCaptureJournalId() {
        return captureJournalId;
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
