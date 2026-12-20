package com.finflow.wallet.saga;

import com.finflow.wallet.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Saga state for one bank↔wallet transfer ({@code bank_transfer_sagas}). Transitions are guarded here. */
@Entity
@Table(name = "bank_transfer_sagas")
public class BankTransferSaga {

    @Id
    @Column(name = "id", length = 36)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(name = "saga_type", nullable = false, length = 16)
    private SagaType sagaType;

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "bank_account_id", nullable = false, length = 64)
    private String bankAccountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private SagaStatus status;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "hold_journal_id")
    private Long holdJournalId;

    @Column(name = "final_journal_id")
    private Long finalJournalId;

    @Column(name = "publish_attempts", nullable = false)
    private int publishAttempts;

    @Column(name = "last_published_at", nullable = false)
    private Instant lastPublishedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected BankTransferSaga() {
    }

    private BankTransferSaga(SagaType type, Long walletId, Long customerUserId, String bankAccountId, BigDecimal amount,
                             String currency, Long holdJournalId) {
        this.id = UUID.randomUUID().toString();
        this.sagaType = type;
        this.walletId = walletId;
        this.customerUserId = customerUserId;
        this.bankAccountId = bankAccountId;
        this.amount = Money.of(amount);
        this.currency = currency;
        this.status = SagaStatus.PENDING;
        this.holdJournalId = holdJournalId;
        this.publishAttempts = 1;
        this.createdAt = Money.now();
        this.updatedAt = createdAt;
        this.lastPublishedAt = createdAt;
    }

    public static BankTransferSaga load(Long walletId, Long userId, String bankAccountId, BigDecimal amount, String currency) {
        return new BankTransferSaga(SagaType.LOAD, walletId, userId, bankAccountId, amount, currency, null);
    }

    public static BankTransferSaga unload(Long walletId, Long userId, String bankAccountId, BigDecimal amount, String currency,
                                          Long holdJournalId) {
        return new BankTransferSaga(SagaType.UNLOAD, walletId, userId, bankAccountId, amount, currency, holdJournalId);
    }

    public void complete(Long journalId) {
        requirePending("complete");
        status = SagaStatus.COMPLETED;
        finalJournalId = journalId;
        finish();
    }

    /** LOAD failure: nothing was posted on the wallet side, so no compensation is needed. */
    public void fail(String reason) {
        requirePending("fail");
        if (sagaType != SagaType.LOAD) {
            throw new IllegalStateException("UNLOAD sagas are compensated, not failed");
        }
        status = SagaStatus.FAILED;
        failureReason = truncate(reason);
        finish();
    }

    /** UNLOAD failure: the PENDING_UNLOAD hold is released back to the wallet by {@code journalId}. */
    public void compensate(String reason, Long journalId) {
        requirePending("compensate");
        if (sagaType != SagaType.UNLOAD) {
            throw new IllegalStateException("Only UNLOAD sagas can be compensated");
        }
        status = SagaStatus.COMPENSATED;
        failureReason = truncate(reason);
        finalJournalId = journalId;
        finish();
    }

    public void markRepublished(Instant now) {
        requirePending("republish");
        publishAttempts++;
        lastPublishedAt = now;
        updatedAt = now;
    }

    private void requirePending(String action) {
        if (status != SagaStatus.PENDING) {
            throw new IllegalStateException("Cannot " + action + " saga " + id + " in status " + status);
        }
    }

    private void finish() {
        completedAt = Money.now();
        updatedAt = completedAt;
    }

    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= 255 ? reason : reason.substring(0, 255);
    }

    public String getId() {
        return id;
    }

    public SagaType getSagaType() {
        return sagaType;
    }

    public Long getWalletId() {
        return walletId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getBankAccountId() {
        return bankAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public SagaStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Long getHoldJournalId() {
        return holdJournalId;
    }

    public Long getFinalJournalId() {
        return finalJournalId;
    }

    public int getPublishAttempts() {
        return publishAttempts;
    }

    public Instant getLastPublishedAt() {
        return lastPublishedAt;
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

    public Instant getCompletedAt() {
        return completedAt;
    }
}
