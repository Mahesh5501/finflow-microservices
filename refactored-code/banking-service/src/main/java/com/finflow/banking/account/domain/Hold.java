package com.finflow.banking.account.domain;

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

/** Lien on an account; reduces available balance until released or expired. */
@Entity
@Table(name = "holds")
public class Hold {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "reason", nullable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private HoldStatus status;

    @Column(name = "placed_by", nullable = false, length = 64)
    private String placedBy;

    @Column(name = "released_by", length = 64)
    private String releasedBy;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Hold() {
    }

    public Hold(Long accountId, BigDecimal amount, String reason, String placedBy, Instant expiresAt, Instant now) {
        this.accountId = accountId;
        this.amount = amount;
        this.reason = reason;
        this.placedBy = placedBy;
        this.expiresAt = expiresAt == null ? null : expiresAt.truncatedTo(ChronoUnit.MILLIS);
        this.status = HoldStatus.ACTIVE;
        this.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public void release(HoldStatus terminalStatus, String actor, Instant now) {
        if (status != HoldStatus.ACTIVE) {
            throw new IllegalStateException("Hold is not active");
        }
        this.status = terminalStatus;
        this.releasedBy = actor;
        this.releasedAt = now.truncatedTo(ChronoUnit.MILLIS);
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public HoldStatus getStatus() {
        return status;
    }

    public String getPlacedBy() {
        return placedBy;
    }

    public String getReleasedBy() {
        return releasedBy;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
