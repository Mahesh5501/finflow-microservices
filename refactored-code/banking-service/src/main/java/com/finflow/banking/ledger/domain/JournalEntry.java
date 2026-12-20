package com.finflow.banking.ledger.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** One balanced business transaction (Σ debits = Σ credits) made of two or more postings. */
@Entity
@Table(name = "journal_entries")
public class JournalEntry {

    @Id
    @Column(name = "id", length = 36)
    private String id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 40)
    private JournalType type;

    @Column(name = "reference", nullable = false, length = 64)
    private String reference;

    @Column(name = "narrative")
    private String narrative;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "channel", nullable = false, length = 32)
    private Channel channel;

    @Column(name = "currency", nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "idempotency_key", length = 64)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private JournalStatus status;

    @Column(name = "reversal_of", length = 36)
    private String reversalOf;

    @Column(name = "reversed_by", length = 36)
    private String reversedBy;

    @Column(name = "created_by", nullable = false, length = 64)
    private String createdBy;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "journal", cascade = CascadeType.PERSIST)
    @OrderBy("id ASC")
    private List<LedgerPosting> postings = new ArrayList<>();

    protected JournalEntry() {
    }

    public JournalEntry(JournalType type, String reference, String narrative, Channel channel, String currency,
                        BigDecimal totalAmount, String idempotencyKey, String reversalOf, String createdBy,
                        String correlationId, Instant createdAt) {
        this.id = UUID.randomUUID().toString();
        this.type = type;
        this.reference = reference;
        this.narrative = narrative;
        this.channel = channel;
        this.currency = currency;
        this.totalAmount = totalAmount;
        this.idempotencyKey = idempotencyKey;
        this.status = JournalStatus.POSTED;
        this.reversalOf = reversalOf;
        this.createdBy = createdBy;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public LedgerPosting addPosting(Long accountId, Direction direction, BigDecimal amount, BigDecimal balanceAfter) {
        LedgerPosting posting = new LedgerPosting(this, accountId, direction, amount, balanceAfter, currency, createdAt);
        postings.add(posting);
        return posting;
    }

    public void markReversed(String reversingJournalId) {
        if (status == JournalStatus.REVERSED) {
            throw new IllegalStateException("Journal already reversed");
        }
        this.status = JournalStatus.REVERSED;
        this.reversedBy = reversingJournalId;
    }

    public BigDecimal totalDebits() {
        return sum(Direction.DEBIT);
    }

    public BigDecimal totalCredits() {
        return sum(Direction.CREDIT);
    }

    private BigDecimal sum(Direction direction) {
        return postings.stream()
                .filter(p -> p.getDirection() == direction)
                .map(LedgerPosting::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public String getId() {
        return id;
    }

    public JournalType getType() {
        return type;
    }

    public String getReference() {
        return reference;
    }

    public String getNarrative() {
        return narrative;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public JournalStatus getStatus() {
        return status;
    }

    public String getReversalOf() {
        return reversalOf;
    }

    public String getReversedBy() {
        return reversedBy;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<LedgerPosting> getPostings() {
        return Collections.unmodifiableList(postings);
    }
}
