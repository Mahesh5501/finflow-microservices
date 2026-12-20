package com.finflow.credit.card.domain;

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

/**
 * Append-only card ledger line. Unique (card_account_id, merchant_reference) makes every posting idempotent;
 * system postings use deterministic references (e.g. {@code INTEREST-<account>-<date>}, {@code PAYMENT-<id>}).
 */
@Entity
@Table(name = "card_transactions")
public class CardTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "card_id")
    private Long cardId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private CardTransactionType type;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 8)
    private Direction direction;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "merchant_name", length = 128)
    private String merchantName;

    @Column(name = "merchant_category", length = 8)
    private String merchantCategory;

    @Column(name = "merchant_reference", nullable = false, length = 64)
    private String merchantReference;

    @Column(name = "original_transaction_id")
    private Long originalTransactionId;

    @Column(length = 255)
    private String description;

    @Column(name = "outstanding_after", nullable = false, precision = 19, scale = 4)
    private BigDecimal outstandingAfter;

    @Column(name = "statement_id")
    private Long statementId;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CardTransaction() {
    }

    public CardTransaction(CardAccount account, Long cardId, CardTransactionType type, BigDecimal amount,
                           String merchantName, String merchantCategory, String merchantReference,
                           Long originalTransactionId, String description, Instant postedAt, Instant now) {
        this.cardAccountId = account.getId();
        this.cardId = cardId;
        this.customerUserId = account.getCustomerUserId();
        this.type = type;
        this.direction = type.direction();
        this.amount = amount;
        this.currency = account.getCurrency();
        this.merchantName = merchantName;
        this.merchantCategory = merchantCategory;
        this.merchantReference = merchantReference;
        this.originalTransactionId = originalTransactionId;
        this.description = description;
        this.outstandingAfter = account.getOutstanding();
        this.postedAt = postedAt;
        this.createdAt = now;
    }

    /** Amount with sign relative to what the customer owes (+ debit, − credit). */
    public BigDecimal signedAmount() {
        return direction == Direction.DEBIT ? amount : amount.negate();
    }

    public void assignStatement(Long statementId) {
        this.statementId = statementId;
    }

    public Long getId() {
        return id;
    }

    public Long getCardAccountId() {
        return cardAccountId;
    }

    public Long getCardId() {
        return cardId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public CardTransactionType getType() {
        return type;
    }

    public Direction getDirection() {
        return direction;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMerchantName() {
        return merchantName;
    }

    public String getMerchantCategory() {
        return merchantCategory;
    }

    public String getMerchantReference() {
        return merchantReference;
    }

    public Long getOriginalTransactionId() {
        return originalTransactionId;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getOutstandingAfter() {
        return outstandingAfter;
    }

    public Long getStatementId() {
        return statementId;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
