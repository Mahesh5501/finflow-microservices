package com.finflow.banking.transaction.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Outbound transfer over a SIMULATED rail: PENDING -> SETTLED | FAILED (failed ones are auto-reversed). */
@Entity
@Table(name = "external_transfers")
public class ExternalTransfer {

    @Id
    @Column(name = "id", length = 36)
    private String id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "journal_id", nullable = false, length = 36)
    private String journalId;

    @Column(name = "settlement_journal_id", length = 36)
    private String settlementJournalId;

    @Column(name = "reversal_journal_id", length = 36)
    private String reversalJournalId;

    @Column(name = "beneficiary_ifsc", nullable = false, length = 11)
    private String beneficiaryIfsc;

    @Column(name = "beneficiary_account_number", nullable = false, length = 18)
    private String beneficiaryAccountNumber;

    @Column(name = "beneficiary_name", nullable = false, length = 100)
    private String beneficiaryName;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private ExternalTransferStatus status;

    @Column(name = "failure_reason", length = 64)
    private String failureReason;

    @Column(name = "rail_reference", length = 40)
    private String railReference;

    @Column(name = "requested_by_user_id", nullable = false)
    private Long requestedByUserId;

    @Column(name = "settle_after", nullable = false)
    private Instant settleAfter;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ExternalTransfer() {
    }

    public ExternalTransfer(Long accountId, String journalId, String beneficiaryIfsc, String beneficiaryAccountNumber,
                            String beneficiaryName, BigDecimal amount, String currency, Long requestedByUserId,
                            Instant settleAfter, Instant now) {
        this.id = UUID.randomUUID().toString();
        this.accountId = accountId;
        this.journalId = journalId;
        this.beneficiaryIfsc = beneficiaryIfsc;
        this.beneficiaryAccountNumber = beneficiaryAccountNumber;
        this.beneficiaryName = beneficiaryName;
        this.amount = amount;
        this.currency = currency;
        this.requestedByUserId = requestedByUserId;
        this.status = ExternalTransferStatus.PENDING;
        this.settleAfter = settleAfter;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void settle(String settlementJournalId, String railReference, Instant now) {
        requirePending();
        this.status = ExternalTransferStatus.SETTLED;
        this.settlementJournalId = settlementJournalId;
        this.railReference = railReference;
        this.updatedAt = now;
    }

    public void fail(String reason, String reversalJournalId, String railReference, Instant now) {
        requirePending();
        this.status = ExternalTransferStatus.FAILED;
        this.failureReason = reason;
        this.reversalJournalId = reversalJournalId;
        this.railReference = railReference;
        this.updatedAt = now;
    }

    private void requirePending() {
        if (status != ExternalTransferStatus.PENDING) {
            throw new IllegalStateException("External transfer is no longer pending");
        }
    }

    public String getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getJournalId() {
        return journalId;
    }

    public String getSettlementJournalId() {
        return settlementJournalId;
    }

    public String getReversalJournalId() {
        return reversalJournalId;
    }

    public String getBeneficiaryIfsc() {
        return beneficiaryIfsc;
    }

    public String getBeneficiaryAccountNumber() {
        return beneficiaryAccountNumber;
    }

    public String getBeneficiaryName() {
        return beneficiaryName;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public ExternalTransferStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getRailReference() {
        return railReference;
    }

    public Long getRequestedByUserId() {
        return requestedByUserId;
    }

    public Instant getSettleAfter() {
        return settleAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
