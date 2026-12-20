package com.finflow.wallet.wallet.application;

import com.finflow.wallet.audit.AuditService;
import com.finflow.wallet.inbox.InboxGuard;
import com.finflow.wallet.ledger.LedgerService;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxWriter;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Applies {@code identity.customer.status-changed}: records the status on the user's wallets (used for the
 * recipient side of KYC-aware limits) and auto-freezes every wallet when the customer is BLOCKED.
 * Unblocking does not auto-unfreeze — an operator with {@code wallet:manage} must review.
 */
@Service
public class CustomerStatusService {

    public static final String CONSUMER = "wallet-service.identity-status";
    public static final String BLOCKED = "BLOCKED";
    public static final String AUTO_FREEZE_REASON = "CUSTOMER_BLOCKED";

    private static final Logger log = LoggerFactory.getLogger(CustomerStatusService.class);

    private final WalletRepository walletRepository;
    private final LedgerService ledger;
    private final InboxGuard inbox;
    private final OutboxWriter outbox;
    private final AuditService audit;

    public CustomerStatusService(
            WalletRepository walletRepository,
            LedgerService ledger,
            InboxGuard inbox,
            OutboxWriter outbox,
            AuditService audit
    ) {
        this.walletRepository = walletRepository;
        this.ledger = ledger;
        this.inbox = inbox;
        this.outbox = outbox;
        this.audit = audit;
    }

    @Transactional
    public boolean onStatusChanged(String eventId, Long userId, String status) {
        if (!inbox.firstDelivery(eventId, CONSUMER)) {
            return false;
        }
        if (userId == null || status == null) {
            log.warn("status-changed event {} missing userId/status — ignored", eventId);
            return false;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        List<Long> walletIds = walletRepository.findByUserIdOrderByIdAsc(userId).stream().map(Wallet::getId).toList();
        if (walletIds.isEmpty()) {
            return true;
        }
        for (Wallet wallet : ledger.lock(walletIds).values()) {
            wallet.recordCustomerStatus(normalized);
            if (BLOCKED.equals(normalized) && wallet.freeze(AUTO_FREEZE_REASON)) {
                outbox.walletEvent(EventTypes.WALLET_FROZEN, wallet.getId(), userId, WalletService.payload(
                        "walletId", wallet.getId(), "userId", userId, "reason", AUTO_FREEZE_REASON));
                audit.record(AuditService.SYSTEM_ACTOR, "WALLET_AUTO_FREEZE", "WALLET", String.valueOf(wallet.getId()),
                        AuditService.SUCCESS, "identityEventId=" + eventId);
            }
        }
        return true;
    }
}
