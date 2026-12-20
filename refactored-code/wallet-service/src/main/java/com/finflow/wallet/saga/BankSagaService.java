package com.finflow.wallet.saga;

import com.finflow.wallet.audit.AuditService;
import com.finflow.wallet.common.Masking;
import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.inbox.InboxGuard;
import com.finflow.wallet.ledger.JournalDraft;
import com.finflow.wallet.ledger.JournalType;
import com.finflow.wallet.ledger.LedgerService;
import com.finflow.wallet.ledger.PostedJournal;
import com.finflow.wallet.limits.LimitPolicy;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxWriter;
import com.finflow.wallet.saga.dto.BankTransferRequest;
import com.finflow.wallet.saga.dto.SagaResponse;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.wallet.application.WalletAccess;
import com.finflow.wallet.wallet.application.WalletService;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.domain.WalletStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/**
 * Bank↔wallet saga (blueprint section 6).
 * <pre>
 * LOAD:   request → saga PENDING + banking.wallet-load.requested
 *         completed → DR BANK_SETTLEMENT / CR wallet, COMPLETED, wallet.bank-load.completed
 *         failed    → FAILED, wallet.bank-load.failed
 * UNLOAD: request → DR wallet / CR PENDING_UNLOAD (hold), saga PENDING + banking.wallet-unload.requested
 *         completed → DR PENDING_UNLOAD / CR BANK_SETTLEMENT, COMPLETED, wallet.bank-unload.completed
 *         failed    → DR PENDING_UNLOAD / CR wallet (compensation), COMPENSATED, wallet.bank-unload.failed
 * </pre>
 * Replies are deduplicated by envelope eventId (processed_events) and by saga state (terminal sagas ignore replies).
 */
@Service
public class BankSagaService {

    public static final String CONSUMER = "wallet-service.banking-replies";

    private static final Logger log = LoggerFactory.getLogger(BankSagaService.class);

    private final BankTransferSagaRepository sagaRepository;
    private final LedgerService ledger;
    private final LimitPolicy limitPolicy;
    private final WalletAccess access;
    private final OutboxWriter outbox;
    private final AuditService audit;
    private final InboxGuard inbox;

    public BankSagaService(
            BankTransferSagaRepository sagaRepository,
            LedgerService ledger,
            LimitPolicy limitPolicy,
            WalletAccess access,
            OutboxWriter outbox,
            AuditService audit,
            InboxGuard inbox
    ) {
        this.sagaRepository = sagaRepository;
        this.ledger = ledger;
        this.limitPolicy = limitPolicy;
        this.access = access;
        this.outbox = outbox;
        this.audit = audit;
        this.inbox = inbox;
    }

    // ------------------------------------------------------------------ start

    @Transactional
    public SagaResponse requestLoad(Long walletId, AuthenticatedUser caller, BankTransferRequest request) {
        Wallet wallet = ledger.lock(walletId);
        access.requireOwner(wallet, caller);
        if (wallet.getStatus() == WalletStatus.CLOSED) {
            throw ApiException.conflict("WALLET_NOT_ACTIVE", "Wallet is CLOSED");
        }
        wallet.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkCredit(wallet, request.amount(), caller.isKycActive());

        BankTransferSaga saga = sagaRepository.save(BankTransferSaga.load(
                wallet.getId(), wallet.getUserId(), request.accountId().trim(), request.amount(), wallet.getCurrency()));
        publishCommand(saga);
        audit.record(caller.actor(), "BANK_LOAD_REQUEST", "SAGA", saga.getId(), AuditService.SUCCESS,
                "walletId=" + wallet.getId() + " account=" + Masking.account(saga.getBankAccountId()) + " amount=" + saga.getAmount());
        log.info("Saga {} LOAD requested wallet={} account={}", saga.getId(), wallet.getId(), Masking.account(saga.getBankAccountId()));
        return SagaResponse.from(saga);
    }

    @Transactional
    public SagaResponse requestUnload(Long walletId, AuthenticatedUser caller, BankTransferRequest request) {
        Wallet wallet = ledger.lock(walletId);
        access.requireOwner(wallet, caller);
        wallet.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkDebit(wallet, request.amount(), caller.isKycActive());

        Long pendingUnload = ledger.systemAccountId(SystemAccount.PENDING_UNLOAD, wallet.getCurrency());
        PostedJournal hold = ledger.post(JournalDraft.transfer(
                JournalType.BANK_UNLOAD_HOLD, wallet.getCurrency(), wallet.getId(), pendingUnload, request.amount(),
                "UNLOAD-HOLD", "Unload to bank (hold)", caller.actor()));

        BankTransferSaga saga = sagaRepository.save(BankTransferSaga.unload(
                wallet.getId(), wallet.getUserId(), request.accountId().trim(), request.amount(), wallet.getCurrency(),
                hold.journalId()));
        publishCommand(saga);
        audit.record(caller.actor(), "BANK_UNLOAD_REQUEST", "SAGA", saga.getId(), AuditService.SUCCESS,
                "walletId=" + wallet.getId() + " account=" + Masking.account(saga.getBankAccountId()) + " amount=" + saga.getAmount());
        log.info("Saga {} UNLOAD requested wallet={} account={}", saga.getId(), wallet.getId(), Masking.account(saga.getBankAccountId()));
        return SagaResponse.from(saga);
    }

    @Transactional(readOnly = true)
    public SagaResponse get(Long walletId, String sagaId, AuthenticatedUser caller) {
        access.readable(walletId, caller);
        BankTransferSaga saga = sagaRepository.findById(sagaId)
                .filter(s -> s.getWalletId().equals(walletId))
                .orElseThrow(() -> ApiException.notFound("SAGA_NOT_FOUND", "Bank transfer not found: " + sagaId));
        return SagaResponse.from(saga);
    }

    // ------------------------------------------------------------------ replies

    /** Applies one core-banking reply exactly once. Returns false for duplicates / late replies. */
    @Transactional
    public boolean handleReply(BankingReply reply) {
        if (!inbox.firstDelivery(reply.eventId(), CONSUMER)) {
            log.info("Duplicate banking reply ignored eventId={} saga={}", reply.eventId(), reply.sagaId());
            return false;
        }
        BankTransferSaga saga = sagaRepository.lockById(reply.sagaId()).orElse(null);
        if (saga == null) {
            log.warn("Banking reply for unknown saga={} type={} — ignored", reply.sagaId(), reply.eventType());
            return false;
        }
        if (saga.getStatus().isTerminal()) {
            log.info("Late banking reply for saga={} already {} — ignored", saga.getId(), saga.getStatus());
            return false;
        }
        if (reply.amount() != null && Money.of(reply.amount()).compareTo(saga.getAmount()) != 0) {
            log.warn("Banking reply amount mismatch saga={} — using saga amount", saga.getId());
        }

        switch (reply.eventType()) {
            case EventTypes.BANKING_WALLET_LOAD_COMPLETED -> completeLoad(requireType(saga, SagaType.LOAD, reply));
            case EventTypes.BANKING_WALLET_LOAD_FAILED -> failLoad(requireType(saga, SagaType.LOAD, reply), reply.reason());
            case EventTypes.BANKING_WALLET_UNLOAD_COMPLETED -> completeUnload(requireType(saga, SagaType.UNLOAD, reply));
            case EventTypes.BANKING_WALLET_UNLOAD_FAILED -> compensateUnload(requireType(saga, SagaType.UNLOAD, reply), reply.reason());
            default -> {
                return false;
            }
        }
        return true;
    }

    private void completeLoad(BankTransferSaga saga) {
        Long bank = ledger.systemAccountId(SystemAccount.BANK_SETTLEMENT, saga.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.BANK_LOAD, saga.getCurrency(), bank, saga.getWalletId(), saga.getAmount(),
                "SAGA-" + saga.getId(), "Load from bank", AuditService.SYSTEM_ACTOR));
        saga.complete(posted.journalId());
        emit(saga, EventTypes.WALLET_BANK_LOAD_COMPLETED, null, posted);
        audit.record(AuditService.SYSTEM_ACTOR, "BANK_LOAD_COMPLETE", "SAGA", saga.getId(), AuditService.SUCCESS,
                "journalId=" + posted.journalId());
    }

    private void failLoad(BankTransferSaga saga, String reason) {
        saga.fail(reason == null ? "BANK_REJECTED" : reason);
        emit(saga, EventTypes.WALLET_BANK_LOAD_FAILED, saga.getFailureReason(), null);
        audit.record(AuditService.SYSTEM_ACTOR, "BANK_LOAD_FAIL", "SAGA", saga.getId(), AuditService.FAILURE,
                "reason=" + saga.getFailureReason());
    }

    private void completeUnload(BankTransferSaga saga) {
        Long pendingUnload = ledger.systemAccountId(SystemAccount.PENDING_UNLOAD, saga.getCurrency());
        Long bank = ledger.systemAccountId(SystemAccount.BANK_SETTLEMENT, saga.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.BANK_UNLOAD_SETTLE, saga.getCurrency(), pendingUnload, bank, saga.getAmount(),
                "SAGA-" + saga.getId(), "Unload to bank (settled)", AuditService.SYSTEM_ACTOR));
        saga.complete(posted.journalId());
        emit(saga, EventTypes.WALLET_BANK_UNLOAD_COMPLETED, null, null);
        audit.record(AuditService.SYSTEM_ACTOR, "BANK_UNLOAD_COMPLETE", "SAGA", saga.getId(), AuditService.SUCCESS,
                "journalId=" + posted.journalId());
    }

    /** Compensation: release the PENDING_UNLOAD hold back to the wallet (allowed even if the wallet is FROZEN). */
    private void compensateUnload(BankTransferSaga saga, String reason) {
        Long pendingUnload = ledger.systemAccountId(SystemAccount.PENDING_UNLOAD, saga.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.BANK_UNLOAD_COMPENSATION, saga.getCurrency(), pendingUnload, saga.getWalletId(), saga.getAmount(),
                "SAGA-" + saga.getId(), "Unload to bank failed — hold released", AuditService.SYSTEM_ACTOR));
        saga.compensate(reason == null ? "BANK_REJECTED" : reason, posted.journalId());
        emit(saga, EventTypes.WALLET_BANK_UNLOAD_FAILED, saga.getFailureReason(), posted);
        audit.record(AuditService.SYSTEM_ACTOR, "BANK_UNLOAD_COMPENSATE", "SAGA", saga.getId(), AuditService.FAILURE,
                "reason=" + saga.getFailureReason() + " journalId=" + posted.journalId());
    }

    // ------------------------------------------------------------------ timeout re-publish

    /** Re-publishes one stale PENDING saga command (core-banking is idempotent on sagaId). */
    @Transactional
    public boolean republishIfStale(String sagaId, Instant staleBefore) {
        BankTransferSaga saga = sagaRepository.lockById(sagaId).orElse(null);
        if (saga == null || saga.getStatus() != SagaStatus.PENDING || !saga.getLastPublishedAt().isBefore(staleBefore)) {
            return false;
        }
        saga.markRepublished(Money.now());
        publishCommand(saga);
        log.info("Saga {} re-published (attempt {})", saga.getId(), saga.getPublishAttempts());
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private void publishCommand(BankTransferSaga saga) {
        String type = saga.getSagaType() == SagaType.LOAD
                ? EventTypes.BANKING_WALLET_LOAD_REQUESTED
                : EventTypes.BANKING_WALLET_UNLOAD_REQUESTED;
        outbox.bankingCommand(type, saga.getId(), saga.getCustomerUserId(), WalletService.payload(
                "sagaId", saga.getId(),
                "walletId", saga.getWalletId(),
                "accountId", saga.getBankAccountId(),
                "customerUserId", saga.getCustomerUserId(),
                "amount", saga.getAmount(),
                "currency", saga.getCurrency()
        ));
    }

    private void emit(BankTransferSaga saga, String eventType, String reason, PostedJournal walletJournal) {
        Map<String, Object> payload = WalletService.payload(
                "sagaId", saga.getId(),
                "walletId", saga.getWalletId(),
                "accountIdMasked", Masking.account(saga.getBankAccountId()),
                "amount", saga.getAmount(),
                "currency", saga.getCurrency(),
                "status", saga.getStatus().name()
        );
        if (reason != null) {
            payload.put("reason", reason);
        }
        if (walletJournal != null) {
            payload.put("journalId", walletJournal.journalId());
            payload.put("balanceAfter", walletJournal.balanceAfter(saga.getWalletId()));
        }
        outbox.walletEvent(eventType, saga.getWalletId(), saga.getCustomerUserId(), payload);
    }

    private static BankTransferSaga requireType(BankTransferSaga saga, SagaType expected, BankingReply reply) {
        if (saga.getSagaType() != expected) {
            throw new IllegalStateException("Reply " + reply.eventType() + " does not match saga " + saga.getId()
                    + " of type " + saga.getSagaType());
        }
        return saga;
    }
}
