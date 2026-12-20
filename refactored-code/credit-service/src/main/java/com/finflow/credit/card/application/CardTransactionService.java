package com.finflow.credit.card.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardAccountStatus;
import com.finflow.credit.card.domain.CardStatus;
import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.dto.CardTransactionResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.card.dto.RefundRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Simulated merchant authorisation + posting. The card account row is locked (SELECT ... FOR UPDATE) before the
 * duplicate check and the available-credit check, so concurrent purchases are serialised per account and can never
 * exceed the limit, and a repeated merchantReference is posted exactly once.
 */
@Service
public class CardTransactionService {

    public record PostingResult(CardTransactionResponse transaction, boolean created) {
    }

    private final CardRepository cards;
    private final CardAccountRepository accounts;
    private final CardTransactionRepository transactions;
    private final OutboxService outbox;
    private final AuditService audit;
    private final Clock clock;

    public CardTransactionService(CardRepository cards, CardAccountRepository accounts,
                                  CardTransactionRepository transactions, OutboxService outbox, AuditService audit,
                                  Clock clock) {
        this.cards = cards;
        this.accounts = accounts;
        this.transactions = transactions;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public PostingResult purchase(Long cardId, PurchaseRequest request, AuthenticatedUser actor) {
        Card snapshot = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(actor, snapshot.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        BigDecimal amount = Money.positive(request.amount(), "amount");

        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Optional<CardTransaction> existing = transactions.findByCardAccountIdAndMerchantReference(account.getId(),
                request.merchantReference());
        if (existing.isPresent()) {
            return replay(existing.get(), cardId, CardTransactionType.PURCHASE, amount);
        }
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        String currency = request.currency() == null ? account.getCurrency() : request.currency();
        if (!account.getCurrency().equals(currency)) {
            throw decline(actor, card, "CURRENCY_NOT_SUPPORTED", "Card account currency is " + account.getCurrency());
        }
        if (card.getStatus() != CardStatus.ACTIVE) {
            throw decline(actor, card, "CARD_NOT_ACTIVE", "Card status is " + card.getStatus());
        }
        if (card.isExpired(Times.today(clock))) {
            throw decline(actor, card, "CARD_EXPIRED", "Card has expired");
        }
        if (account.getStatus() != CardAccountStatus.ACTIVE) {
            throw decline(actor, card, "ACCOUNT_NOT_ACTIVE", "Card account status is " + account.getStatus());
        }
        if (!account.canSpend(amount)) {
            throw decline(actor, card, "INSUFFICIENT_CREDIT", "Amount exceeds available credit");
        }
        Instant now = Times.now(clock);
        account.debit(amount, now);
        CardTransaction posted = transactions.save(new CardTransaction(account, card.getId(),
                CardTransactionType.PURCHASE, amount, request.merchantName(), request.merchantCategory(),
                request.merchantReference(), null, request.description(), now, now));
        publishPosted(posted, account, card.getLast4());
        audit.record(actor.actor(), "CARD_PURCHASE", "CARD_TRANSACTION", posted.getId(), AuditService.SUCCESS,
                "amount=" + amount.toPlainString());
        return new PostingResult(CardTransactionResponse.from(posted), true);
    }

    @Transactional
    public PostingResult refund(Long cardId, Long originalTransactionId, RefundRequest request, AuthenticatedUser actor) {
        Card card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(actor, card.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        BigDecimal amount = Money.positive(request.amount(), "amount");

        CardAccount account = accounts.findByIdForUpdate(card.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Optional<CardTransaction> existing = transactions.findByCardAccountIdAndMerchantReference(account.getId(),
                request.merchantReference());
        if (existing.isPresent()) {
            return replay(existing.get(), cardId, CardTransactionType.REFUND, amount);
        }
        CardTransaction original = transactions.findById(originalTransactionId)
                .filter(t -> t.getCardAccountId().equals(account.getId()))
                .orElseThrow(() -> ApiException.notFound("Card transaction"));
        if (original.getType() != CardTransactionType.PURCHASE) {
            throw ApiException.unprocessable("NOT_REFUNDABLE", "Only purchases can be refunded");
        }
        BigDecimal refunded = transactions.sumByOriginalAndType(original.getId(), CardTransactionType.REFUND);
        if (refunded.add(amount).compareTo(original.getAmount()) > 0) {
            throw ApiException.unprocessable("REFUND_EXCEEDS_ORIGINAL", "Refunds would exceed the original purchase");
        }
        Instant now = Times.now(clock);
        account.credit(amount, now);
        CardTransaction posted = transactions.save(new CardTransaction(account, card.getId(),
                CardTransactionType.REFUND, amount, original.getMerchantName(), original.getMerchantCategory(),
                request.merchantReference(), original.getId(), "Refund of transaction " + original.getId(), now, now));
        publishPosted(posted, account, card.getLast4());
        audit.record(actor.actor(), "CARD_REFUND", "CARD_TRANSACTION", posted.getId(), AuditService.SUCCESS,
                "amount=" + amount.toPlainString() + ",original=" + original.getId());
        return new PostingResult(CardTransactionResponse.from(posted), true);
    }

    @Transactional(readOnly = true)
    public CursorPage<CardTransactionResponse> list(Long cardId, AuthenticatedUser user, Integer limit, String cursor) {
        Card card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(user, card.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        List<CardTransaction> rows = transactions.page(card.getCardAccountId(), key.createdAt(), key.id(),
                CursorKey.fetch(size));
        return CursorPage.of(rows, size, CardTransactionResponse::from, CardTransaction::getCreatedAt,
                CardTransaction::getId);
    }

    private PostingResult replay(CardTransaction existing, Long cardId, CardTransactionType type, BigDecimal amount) {
        if (existing.getType() != type || existing.getAmount().compareTo(amount) != 0
                || (existing.getCardId() != null && !existing.getCardId().equals(cardId))) {
            throw ApiException.conflict("MERCHANT_REFERENCE_CONFLICT",
                    "merchantReference was already used for a different transaction");
        }
        return new PostingResult(CardTransactionResponse.from(existing, true), false);
    }

    private ApiException decline(AuthenticatedUser actor, Card card, String code, String detail) {
        audit.recordIsolated(actor.actor(), "CARD_AUTHORIZATION", "CARD", card.getId(), AuditService.FAILURE, code);
        return ApiException.unprocessable(code, detail);
    }

    private void publishPosted(CardTransaction txn, CardAccount account, String last4) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("transactionId", txn.getId());
        payload.put("cardAccountId", account.getId());
        payload.put("cardLast4", last4);
        payload.put("type", txn.getType().name());
        payload.put("amount", txn.getAmount());
        payload.put("currency", txn.getCurrency());
        payload.put("merchantName", txn.getMerchantName());
        payload.put("availableCredit", account.getAvailableCredit());
        outbox.creditEvent("credit.card.transaction-posted", "CARD_ACCOUNT", account.getId(),
                account.getCustomerUserId(), payload);
    }
}
