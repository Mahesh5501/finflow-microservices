package com.finflow.wallet.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** One business transaction in {@code wallet_journal}; immutable once written. */
@Entity
@Table(name = "wallet_journal")
public class JournalEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "journal_type", nullable = false, length = 40, updatable = false)
    private JournalType journalType;

    @Column(name = "reference", length = 128, updatable = false)
    private String reference;

    @Column(name = "description", length = 255, updatable = false)
    private String description;

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)", updatable = false)
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal totalAmount;

    @Column(name = "initiated_by", length = 64, updatable = false)
    private String initiatedBy;

    @Column(name = "correlation_id", length = 64, updatable = false)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JournalEntry() {
    }

    public JournalEntry(
            JournalType journalType,
            String reference,
            String description,
            String currency,
            BigDecimal totalAmount,
            String initiatedBy,
            String correlationId,
            Instant createdAt
    ) {
        this.journalType = journalType;
        this.reference = reference;
        this.description = description;
        this.currency = currency;
        this.totalAmount = totalAmount;
        this.initiatedBy = initiatedBy;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public JournalType getJournalType() {
        return journalType;
    }

    public String getReference() {
        return reference;
    }

    public String getDescription() {
        return description;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public String getInitiatedBy() {
        return initiatedBy;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
