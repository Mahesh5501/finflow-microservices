package com.finflow.credit.billing.domain;

import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.Direction;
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

@Entity
@Table(name = "statement_lines")
public class StatementLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "statement_id", nullable = false)
    private Long statementId;

    @Column(name = "transaction_id", nullable = false)
    private Long transactionId;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private CardTransactionType type;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 8)
    private Direction direction;

    @Column(length = 255)
    private String description;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    protected StatementLine() {
    }

    public StatementLine(Long statementId, CardTransaction txn) {
        this.statementId = statementId;
        this.transactionId = txn.getId();
        this.postedAt = txn.getPostedAt();
        this.type = txn.getType();
        this.direction = txn.getDirection();
        this.description = txn.getMerchantName() != null ? txn.getMerchantName() : txn.getDescription();
        this.amount = txn.getAmount();
    }

    public Long getId() {
        return id;
    }

    public Long getTransactionId() {
        return transactionId;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public CardTransactionType getType() {
        return type;
    }

    public Direction getDirection() {
        return direction;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
