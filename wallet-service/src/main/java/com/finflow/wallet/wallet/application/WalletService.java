package com.finflow.wallet.wallet.application;

import com.finflow.wallet.audit.AuditService;
import com.finflow.wallet.common.Cursor;
import com.finflow.wallet.common.CursorPage;
import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.ledger.JournalDraft;
import com.finflow.wallet.ledger.JournalType;
import com.finflow.wallet.ledger.LedgerService;
import com.finflow.wallet.ledger.PostedJournal;
import com.finflow.wallet.ledger.Posting;
import com.finflow.wallet.ledger.PostingRepository;
import com.finflow.wallet.limits.LimitPolicy;
import com.finflow.wallet.outbox.EventTypes;
import com.finflow.wallet.outbox.OutboxWriter;
import com.finflow.wallet.payment.TopUpPaymentProvider;
import com.finflow.wallet.payment.TopUpPaymentResult;
import com.finflow.wallet.security.AuthenticatedUser;
import com.finflow.wallet.security.WalletProperties;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.TransactionType;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.dto.HistoryItem;
import com.finflow.wallet.wallet.dto.LimitsResponse;
import com.finflow.wallet.wallet.dto.TopUpRequest;
import com.finflow.wallet.wallet.dto.TopUpResponse;
import com.finflow.wallet.wallet.dto.TransactionResponse;
import com.finflow.wallet.wallet.dto.TransferRequest;
import com.finflow.wallet.wallet.dto.TransferResponse;
import com.finflow.wallet.wallet.dto.WalletResponse;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Wallet use cases. Every balance change goes through {@link LedgerService} as a balanced journal, and every
 * externally visible change appends an outbox event + audit row in the same transaction.
 */
@Service
public class WalletService {

    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("INR", "USD", "EUR", "GBP");
    private static final int LEGACY_TRANSACTIONS_LIMIT = 100;

    private final WalletRepository walletRepository;
    private final PostingRepository postingRepository;
    private final LedgerService ledger;
    private final LimitPolicy limitPolicy;
    private final TopUpPaymentProvider topUpPaymentProvider;
    private final OutboxWriter outbox;
    private final AuditService audit;
    private final WalletAccess access;
    private final String defaultCurrency;

    public WalletService(
            WalletRepository walletRepository,
            PostingRepository postingRepository,
            LedgerService ledger,
            LimitPolicy limitPolicy,
            TopUpPaymentProvider topUpPaymentProvider,
            OutboxWriter outbox,
            AuditService audit,
            WalletAccess access,
            WalletProperties walletProperties
    ) {
        this.walletRepository = walletRepository;
        this.postingRepository = postingRepository;
        this.ledger = ledger;
        this.limitPolicy = limitPolicy;
        this.topUpPaymentProvider = topUpPaymentProvider;
        this.outbox = outbox;
        this.audit = audit;
        this.access = access;
        this.defaultCurrency = walletProperties.getDefaultCurrency().trim().toUpperCase(Locale.ROOT);
    }

    public String defaultCurrency() {
        return defaultCurrency;
    }

    // ------------------------------------------------------------------ create / read

    /** Creates a zero-balance wallet; one per customer per currency (409 on duplicate). */
    @Transactional
    public WalletResponse createWallet(AuthenticatedUser caller, String currency) {
        String ccy = normalizeCurrency(currency);
        if (walletRepository.existsByUserIdAndCurrency(caller.userId(), ccy)) {
            throw ApiException.conflict("WALLET_ALREADY_EXISTS", "Wallet already exists for this user and currency " + ccy);
        }
        Wallet wallet;
        try {
            wallet = walletRepository.saveAndFlush(Wallet.customer(caller.userId(), ccy, caller.customerStatus()));
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("WALLET_ALREADY_EXISTS", "Wallet already exists for this user and currency " + ccy);
        }
        outbox.walletEvent(EventTypes.WALLET_CREATED, wallet.getId(), wallet.getUserId(), payload(
                "walletId", wallet.getId(),
                "userId", wallet.getUserId(),
                "currency", wallet.getCurrency()
        ));
        audit.record(caller.actor(), "WALLET_CREATE", "WALLET", String.valueOf(wallet.getId()), AuditService.SUCCESS,
                "currency=" + ccy);
        return WalletResponse.from(wallet);
    }

    @Transactional(readOnly = true)
    public boolean hasWallet(Long userId, String currency) {
        return walletRepository.existsByUserIdAndCurrency(userId, normalizeCurrency(currency));
    }

    /** Get-or-create used by the legacy {@code /customer/wallet} endpoints. */
    @Transactional
    public WalletResponse ensureWallet(AuthenticatedUser caller, String currency) {
        String ccy = normalizeCurrency(currency);
        return walletRepository.findByUserIdAndCurrency(caller.userId(), ccy)
                .map(WalletResponse::from)
                .orElseGet(() -> createWallet(caller, ccy));
    }

    @Transactional(readOnly = true)
    public WalletResponse getWallet(Long walletId, AuthenticatedUser caller) {
        return WalletResponse.from(access.readable(walletId, caller));
    }

    /**
     * Commerce contract {@code GET /users/{userId}/wallet}: the wallet in {@code currency}
     * (default currency when omitted, falling back to the user's oldest wallet).
     */
    @Transactional(readOnly = true)
    public WalletResponse getWalletByUser(Long userId, String currency, AuthenticatedUser caller) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive");
        }
        if (!userId.equals(caller.userId()) && !access.canManage(caller)) {
            throw ApiException.forbidden("Cannot read another user's wallet");
        }
        if (currency != null && !currency.isBlank()) {
            return walletRepository.findByUserIdAndCurrency(userId, normalizeCurrency(currency))
                    .map(WalletResponse::from)
                    .orElseThrow(() -> ApiException.notFound("WALLET_NOT_FOUND", "Wallet not found for user in " + currency));
        }
        return walletRepository.findByUserIdAndCurrency(userId, defaultCurrency)
                .or(() -> walletRepository.findByUserIdOrderByIdAsc(userId).stream().findFirst())
                .map(WalletResponse::from)
                .orElseThrow(() -> ApiException.notFound("WALLET_NOT_FOUND", "Wallet not found for user: " + userId));
    }

    /** Own wallets; {@code wallet:manage} may pass another {@code userId}. */
    @Transactional(readOnly = true)
    public List<WalletResponse> listWallets(AuthenticatedUser caller, Long userId) {
        Long target = userId == null ? caller.userId() : userId;
        if (!target.equals(caller.userId()) && !access.canManage(caller)) {
            throw ApiException.forbidden("Cannot list another user's wallets");
        }
        return walletRepository.findByUserIdOrderByIdAsc(target).stream().map(WalletResponse::from).toList();
    }

    /** Cursor-paginated postings, newest first. */
    @Transactional(readOnly = true)
    public CursorPage<HistoryItem> history(Long walletId, AuthenticatedUser caller, Integer limit, String cursorToken) {
        access.readable(walletId, caller);
        int size = Cursor.clampLimit(limit);
        Cursor cursor = Cursor.decode(cursorToken);
        PageRequest page = PageRequest.of(0, size + 1);
        List<Posting> rows = cursor == null
                ? postingRepository.findFirstPage(walletId, page)
                : postingRepository.findPageAfter(walletId, cursor.createdAt(), cursor.id(), page);
        boolean hasMore = rows.size() > size;
        List<Posting> pageRows = hasMore ? rows.subList(0, size) : rows;
        String next = null;
        if (hasMore) {
            Posting last = pageRows.get(pageRows.size() - 1);
            next = new Cursor(last.getCreatedAt(), last.getId()).encode();
        }
        return new CursorPage<>(pageRows.stream().map(WalletService::toHistoryItem).toList(), next, hasMore);
    }

    /** Legacy flat list (latest 100) kept for the commerce integration path. */
    @Transactional(readOnly = true)
    public List<TransactionResponse> legacyTransactions(Long walletId, AuthenticatedUser caller) {
        access.readable(walletId, caller);
        return postingRepository.findFirstPage(walletId, PageRequest.of(0, LEGACY_TRANSACTIONS_LIMIT)).stream()
                .map(p -> new TransactionResponse(
                        p.getJournal().getId(),
                        walletId,
                        TransactionType.from(p.getJournal().getJournalType(), p.getDirection()),
                        p.getAmount(),
                        p.getBalanceAfter(),
                        null,
                        null,
                        null,
                        null,
                        p.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public LimitsResponse limits(Long walletId, AuthenticatedUser caller) {
        Wallet wallet = access.readable(walletId, caller);
        boolean kyc = wallet.getUserId().equals(caller.userId())
                ? caller.isKycActive()
                : LimitPolicy.isKycActive(wallet.getCustomerStatus());
        LimitPolicy.LimitUsage usage = limitPolicy.usage(wallet, kyc);
        return new LimitsResponse(
                walletId,
                usage.limits().tier(),
                usage.limits().perTransactionMax(),
                usage.limits().dailyDebitLimit(),
                usage.dailyDebitUsed(),
                usage.dailyDebitRemaining(),
                usage.limits().maxBalance(),
                usage.balance()
        );
    }

    // ------------------------------------------------------------------ money movement

    /**
     * Top-up via the SIMULATED card/UPI provider: DR TOPUP_CLEARING / CR wallet.
     * The capture runs while the wallet row is locked; the stub is instant (a real PG would use an async
     * authorise→webhook flow instead of holding the lock).
     */
    @Transactional
    public TopUpResponse topUp(Long walletId, AuthenticatedUser caller, TopUpRequest request) {
        Wallet wallet = ledger.lock(walletId);
        access.requireOwner(wallet, caller);
        wallet.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkCredit(wallet, request.amount(), caller.isKycActive());

        TopUpPaymentResult capture = topUpPaymentProvider.capture(
                caller.userId(), request.amount(), wallet.getCurrency(), request.paymentMethod(), request.paymentReference());
        if (!capture.approved()) {
            throw ApiException.unprocessable("TOP_UP_DECLINED",
                    capture.failureCode() == null ? "PAYMENT_DECLINED" : capture.failureCode());
        }

        Long clearing = ledger.systemAccountId(SystemAccount.TOPUP_CLEARING, wallet.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.TOP_UP, wallet.getCurrency(), clearing, wallet.getId(), request.amount(),
                capture.providerReference(), "Top-up via " + request.paymentMethod() + " (simulated)", caller.actor()));

        BigDecimal balanceAfter = posted.balanceAfter(wallet.getId());
        outbox.walletEvent(EventTypes.WALLET_TOPPED_UP, wallet.getId(), wallet.getUserId(), payload(
                "walletId", wallet.getId(),
                "journalId", posted.journalId(),
                "amount", Money.of(request.amount()),
                "currency", wallet.getCurrency(),
                "balanceAfter", balanceAfter,
                "paymentMethod", request.paymentMethod().name(),
                "providerReference", capture.providerReference()
        ));
        audit.record(caller.actor(), "WALLET_TOP_UP", "WALLET", String.valueOf(wallet.getId()), AuditService.SUCCESS,
                "journalId=" + posted.journalId() + " amount=" + Money.of(request.amount()));
        return new TopUpResponse(posted.journalId(), wallet.getId(), Money.of(request.amount()), balanceAfter,
                capture.providerReference(), false, posted.createdAt());
    }

    /** P2P: DR sender / CR recipient. Locks both rows in ascending id order. */
    @Transactional
    public TransferResponse transfer(Long fromWalletId, AuthenticatedUser caller, TransferRequest request) {
        Wallet fromUnlocked = access.readable(fromWalletId, caller);
        access.requireOwner(fromUnlocked, caller);
        Long toWalletId = resolveRecipient(fromUnlocked, request);
        if (fromWalletId.equals(toWalletId)) {
            throw ApiException.badRequest("SAME_WALLET", "From and to wallet must be different");
        }

        Map<Long, Wallet> locked = ledger.lock(List.of(fromWalletId, toWalletId));
        Wallet from = locked.get(fromWalletId);
        Wallet to = locked.get(toWalletId);
        if (!to.isCustomer()) {
            throw ApiException.notFound("WALLET_NOT_FOUND", "Recipient wallet not found: " + toWalletId);
        }
        if (!from.getCurrency().equals(to.getCurrency())) {
            throw ApiException.unprocessable("CURRENCY_MISMATCH",
                    "Wallets must use the same currency. from=" + from.getCurrency() + ", to=" + to.getCurrency());
        }
        from.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkDebit(from, request.amount(), caller.isKycActive());
        limitPolicy.checkIncoming(to, request.amount(), LimitPolicy.isKycActive(to.getCustomerStatus()));

        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.P2P_TRANSFER, from.getCurrency(), from.getId(), to.getId(), request.amount(),
                "P2P-" + from.getId() + "-" + to.getId(), request.note(), caller.actor()));

        outbox.walletEvent(EventTypes.WALLET_TRANSFER_COMPLETED, from.getId(), from.getUserId(), payload(
                "transferId", posted.journalId(),
                "fromWalletId", from.getId(),
                "toWalletId", to.getId(),
                "fromUserId", from.getUserId(),
                "toUserId", to.getUserId(),
                "amount", Money.of(request.amount()),
                "currency", from.getCurrency()
        ));
        audit.record(caller.actor(), "WALLET_TRANSFER", "WALLET", String.valueOf(from.getId()), AuditService.SUCCESS,
                "journalId=" + posted.journalId() + " toWalletId=" + to.getId() + " amount=" + Money.of(request.amount()));
        return new TransferResponse(posted.journalId(), from.getId(), to.getId(), Money.of(request.amount()),
                posted.balanceAfter(from.getId()), posted.balanceAfter(to.getId()), false, posted.createdAt());
    }

    /** Legacy commerce charge ({@code POST /wallets/{id}/withdrawals}): DR wallet / CR MERCHANT_SETTLEMENT. */
    @Transactional
    public TransactionResponse legacyWithdraw(Long walletId, AuthenticatedUser caller, BigDecimal amount, String reference) {
        Wallet wallet = ledger.lock(walletId);
        access.requireOwner(wallet, caller);
        wallet.recordCustomerStatus(caller.customerStatus());
        limitPolicy.checkDebit(wallet, amount, caller.isKycActive());
        Long merchant = ledger.systemAccountId(SystemAccount.MERCHANT_SETTLEMENT, wallet.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.LEGACY_WITHDRAWAL, wallet.getCurrency(), wallet.getId(), merchant, amount,
                reference, "Commerce charge (legacy withdrawal API)", caller.actor()));
        outbox.walletEvent(EventTypes.WALLET_PAYMENT_CAPTURED, wallet.getId(), wallet.getUserId(), payload(
                "paymentId", null,
                "orderId", null,
                "reference", reference,
                "walletId", wallet.getId(),
                "journalId", posted.journalId(),
                "amount", Money.of(amount),
                "currency", wallet.getCurrency()
        ));
        audit.record(caller.actor(), "WALLET_LEGACY_WITHDRAW", "WALLET", String.valueOf(wallet.getId()), AuditService.SUCCESS,
                "journalId=" + posted.journalId() + " amount=" + Money.of(amount));
        return legacyResponse(posted, wallet.getId(), TransactionType.WITHDRAW, amount);
    }

    /**
     * Legacy commerce refund ({@code POST /wallets/{id}/deposits}): DR MERCHANT_SETTLEMENT / CR wallet.
     * Not capped per order — new integrations should use the payments/refunds API, which is.
     */
    @Transactional
    public TransactionResponse legacyDeposit(Long walletId, AuthenticatedUser caller, BigDecimal amount, String reference) {
        Wallet wallet = ledger.lock(walletId);
        if (!wallet.isCustomer() || (!wallet.getUserId().equals(caller.userId()) && !access.canManage(caller))) {
            throw ApiException.forbidden("Not your wallet");
        }
        Long merchant = ledger.systemAccountId(SystemAccount.MERCHANT_SETTLEMENT, wallet.getCurrency());
        PostedJournal posted = ledger.post(JournalDraft.transfer(
                JournalType.LEGACY_DEPOSIT, wallet.getCurrency(), merchant, wallet.getId(), amount,
                reference, "Commerce refund (legacy deposit API)", caller.actor()));
        outbox.walletEvent(EventTypes.WALLET_REFUND_COMPLETED, wallet.getId(), wallet.getUserId(), payload(
                "refundId", null,
                "paymentId", null,
                "orderId", null,
                "reference", reference,
                "walletId", wallet.getId(),
                "journalId", posted.journalId(),
                "amount", Money.of(amount),
                "currency", wallet.getCurrency()
        ));
        audit.record(caller.actor(), "WALLET_LEGACY_DEPOSIT", "WALLET", String.valueOf(wallet.getId()), AuditService.SUCCESS,
                "journalId=" + posted.journalId() + " amount=" + Money.of(amount));
        return legacyResponse(posted, wallet.getId(), TransactionType.DEPOSIT, amount);
    }

    // ------------------------------------------------------------------ freeze

    @Transactional
    public WalletResponse freeze(Long walletId, AuthenticatedUser caller, String reason) {
        access.requireManage(caller);
        Wallet wallet = ledger.lock(walletId);
        if (wallet.freeze(reason)) {
            outbox.walletEvent(EventTypes.WALLET_FROZEN, wallet.getId(), wallet.getUserId(), payload(
                    "walletId", wallet.getId(), "userId", wallet.getUserId(), "reason", reason));
            audit.record(caller.actor(), "WALLET_FREEZE", "WALLET", String.valueOf(walletId), AuditService.SUCCESS, null);
        }
        return WalletResponse.from(wallet);
    }

    @Transactional
    public WalletResponse unfreeze(Long walletId, AuthenticatedUser caller) {
        access.requireManage(caller);
        Wallet wallet = ledger.lock(walletId);
        if (wallet.unfreeze()) {
            outbox.walletEvent(EventTypes.WALLET_UNFROZEN, wallet.getId(), wallet.getUserId(), payload(
                    "walletId", wallet.getId(), "userId", wallet.getUserId()));
            audit.record(caller.actor(), "WALLET_UNFREEZE", "WALLET", String.valueOf(walletId), AuditService.SUCCESS, null);
        }
        return WalletResponse.from(wallet);
    }

    // ------------------------------------------------------------------ helpers

    private Long resolveRecipient(Wallet from, TransferRequest request) {
        if (request.toWalletId() != null) {
            return request.toWalletId();
        }
        return walletRepository.findByUserIdAndCurrency(request.recipientUserId(), from.getCurrency())
                .map(Wallet::getId)
                .orElseThrow(() -> ApiException.notFound("RECIPIENT_WALLET_NOT_FOUND",
                        "Recipient has no " + from.getCurrency() + " wallet"));
    }

    private static TransactionResponse legacyResponse(PostedJournal posted, Long walletId, TransactionType type, BigDecimal amount) {
        return new TransactionResponse(posted.journalId(), walletId, type, Money.of(amount),
                posted.balanceAfter(walletId), null, null, null, false, posted.createdAt());
    }

    private static HistoryItem toHistoryItem(Posting p) {
        return new HistoryItem(
                p.getId(),
                p.getJournal().getId(),
                p.getJournal().getJournalType(),
                TransactionType.from(p.getJournal().getJournalType(), p.getDirection()),
                p.getDirection(),
                p.getAmount(),
                p.getBalanceAfter(),
                p.getCurrency(),
                p.getJournal().getReference(),
                p.getJournal().getDescription(),
                p.getCreatedAt()
        );
    }

    static String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency is required");
        }
        String ccy = currency.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_CURRENCIES.contains(ccy)) {
            throw ApiException.badRequest("UNSUPPORTED_CURRENCY", "Currency must be one of " + SUPPORTED_CURRENCIES);
        }
        return ccy;
    }

    /** Ordered map that tolerates null values (Map.of does not). */
    public static Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
