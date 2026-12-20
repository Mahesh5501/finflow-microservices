package com.finflow.wallet.merchant;

import com.finflow.wallet.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "wallet_refunds",
        uniqueConstraints = @UniqueConstraint(name = "uk_wallet_refunds_reference", columnNames = {"payment_id", "refund_reference"}))
public class WalletRefund {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "refund_reference", nullable = false, length = 64)
    private String refundReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "journal_id", nullable = false)
    private Long journalId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WalletRefund() {
    }

    public WalletRefund(Long paymentId, String refundReference, BigDecimal amount, String reason, Long journalId) {
        this.paymentId = paymentId;
        this.refundReference = refundReference;
        this.amount = Money.of(amount);
        this.reason = reason;
        this.journalId = journalId;
        this.createdAt = Money.now();
    }

    public Long getId() {
        return id;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public String getRefundReference() {
        return refundReference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public Long getJournalId() {
        return journalId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
