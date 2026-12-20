package com.finflow.credit.card.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.domain.BlockType;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardStatus;
import com.finflow.credit.card.domain.PinPolicy;
import com.finflow.credit.card.dto.ActivateCardRequest;
import com.finflow.credit.card.dto.BlockCardRequest;
import com.finflow.credit.card.dto.BlockCardResponse;
import com.finflow.credit.card.dto.CardAccountResponse;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.PinChangeResponse;
import com.finflow.credit.card.dto.PinRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Card lifecycle: view, activation, PIN, block/unblock. Locks always taken account → card. */
@Service
public class CardService {

    private final CardRepository cards;
    private final CardAccountRepository accounts;
    private final CardIssuanceService issuance;
    private final PasswordEncoder pinEncoder;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public CardService(CardRepository cards, CardAccountRepository accounts, CardIssuanceService issuance,
                       PasswordEncoder pinEncoder, OutboxService outbox, AuditService audit,
                       CreditProperties properties, Clock clock) {
        this.cards = cards;
        this.accounts = accounts;
        this.issuance = issuance;
        this.pinEncoder = pinEncoder;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CursorPage<CardResponse> list(AuthenticatedUser user, Long customerUserId, Integer limit, String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.CARDS_MANAGE) ? customerUserId : user.userId();
        List<Card> rows = cards.page(owner, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, CardResponse::from, Card::getCreatedAt, Card::getId);
    }

    @Transactional(readOnly = true)
    public CardResponse get(Long cardId, AuthenticatedUser user) {
        return CardResponse.from(loadOwned(cardId, user));
    }

    @Transactional(readOnly = true)
    public CardAccountResponse getAccount(Long accountId, AuthenticatedUser user) {
        CardAccount account = accounts.findById(accountId).orElseThrow(() -> ApiException.notFound("Card account"));
        Permissions.requireOwnerOrManager(user, account.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card account");
        List<CardResponse> accountCards = cards.findByCardAccountIdOrderByIdAsc(accountId).stream()
                .map(CardResponse::from).toList();
        return CardAccountResponse.from(account, accountCards);
    }

    @Transactional
    public CardResponse activate(Long cardId, ActivateCardRequest request, AuthenticatedUser user) {
        Card snapshot = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwner(user, snapshot.getCustomerUserId(), "Card");
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        if (card.getStatus() == CardStatus.ACTIVE) {
            throw ApiException.conflict("CARD_ALREADY_ACTIVE", "Card is already active");
        }
        if (card.getStatus() != CardStatus.ISSUED) {
            throw ApiException.conflict("CARD_NOT_ACTIVATABLE", "Card cannot be activated in status " + card.getStatus());
        }
        if (card.isExpired(Times.today(clock))) {
            throw ApiException.unprocessable("CARD_EXPIRED", "Card has expired");
        }
        if (!card.matchesActivationDetails(request.last4(), request.expiryMonth(), request.expiryYear())) {
            audit.recordIsolated(user.actor(), "CARD_ACTIVATION", "CARD", cardId, AuditService.FAILURE,
                    "details mismatch");
            throw ApiException.unprocessable("ACTIVATION_DETAILS_MISMATCH", "Card details do not match");
        }
        Instant now = Times.now(clock);
        card.activate(now);
        account.activate(now);
        outbox.creditEvent("credit.card.activated", "CARD", card.getId(), card.getCustomerUserId(),
                cardPayload(card));
        audit.record(user.actor(), "CARD_ACTIVATION", "CARD", cardId, AuditService.SUCCESS, null);
        return CardResponse.from(card);
    }

    /**
     * Sets the first PIN or changes it. A wrong current PIN increments the attempt counter (committed even though
     * the request fails); the configured number of failures (default 3) moves the card to PIN_LOCKED.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public PinChangeResponse setPin(Long cardId, PinRequest request, AuthenticatedUser user) {
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwner(user, card.getCustomerUserId(), "Card");
        if (card.getStatus() == CardStatus.PIN_LOCKED) {
            throw new ApiException(HttpStatus.LOCKED, "PIN_LOCKED", "PIN is locked; contact the bank to reset it");
        }
        if (card.getStatus() != CardStatus.ACTIVE) {
            throw ApiException.unprocessable("CARD_NOT_ACTIVE", "Card must be ACTIVE to manage the PIN");
        }
        PinPolicy.validate(request.newPin());
        Instant now = Times.now(clock);
        boolean firstPin = !card.hasPin();
        if (!firstPin) {
            if (request.currentPin() == null || request.currentPin().isBlank()) {
                throw ApiException.badRequest("CURRENT_PIN_REQUIRED", "currentPin is required to change the PIN");
            }
            if (!pinEncoder.matches(request.currentPin(), card.getPinHash())) {
                int max = properties.card().maxPinAttempts();
                boolean locked = card.registerFailedPinAttempt(max, now);
                if (locked) {
                    Map<String, Object> payload = cardPayload(card);
                    payload.put("reason", "PIN_LOCKED");
                    outbox.creditEvent("credit.card.blocked", "CARD", card.getId(), card.getCustomerUserId(), payload);
                    audit.record(user.actor(), "PIN_LOCKED", "CARD", cardId, AuditService.FAILURE,
                            "attempts=" + card.getPinAttempts());
                    throw new ApiException(HttpStatus.LOCKED, "PIN_LOCKED",
                            "Too many incorrect PIN attempts; PIN is locked");
                }
                audit.record(user.actor(), "PIN_CHANGE", "CARD", cardId, AuditService.FAILURE,
                        "attempts=" + card.getPinAttempts());
                throw ApiException.unprocessable("INVALID_PIN",
                        "Current PIN is incorrect; " + (max - card.getPinAttempts()) + " attempt(s) remaining");
            }
            if (pinEncoder.matches(request.newPin(), card.getPinHash())) {
                throw ApiException.unprocessable("PIN_REUSE", "New PIN must differ from the current PIN");
            }
        }
        card.setPin(pinEncoder.encode(request.newPin()), now);
        Map<String, Object> payload = cardPayload(card);
        payload.put("firstPin", firstPin);
        outbox.creditEvent("credit.card.pin-changed", "CARD", card.getId(), card.getCustomerUserId(), payload);
        audit.record(user.actor(), firstPin ? "PIN_SET" : "PIN_CHANGE", "CARD", cardId, AuditService.SUCCESS, null);
        return new PinChangeResponse(card.getId(), card.getLast4(), firstPin ? "PIN_SET" : "PIN_CHANGED");
    }

    @Transactional
    public CardResponse unlockPin(Long cardId, AuthenticatedUser employee) {
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        if (card.getStatus() != CardStatus.PIN_LOCKED) {
            throw ApiException.conflict("PIN_NOT_LOCKED", "Card PIN is not locked");
        }
        card.unlockPin(Times.now(clock));
        audit.record(employee.actor(), "PIN_UNLOCK", "CARD", cardId, AuditService.SUCCESS, "pin reset required");
        return CardResponse.from(card);
    }

    @Transactional
    public BlockCardResponse block(Long cardId, BlockCardRequest request, AuthenticatedUser user) {
        Card snapshot = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(user, snapshot.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        if (card.isPermanentlyBlocked()) {
            throw ApiException.conflict("CARD_PERMANENTLY_BLOCKED", "Card is already permanently blocked");
        }
        if (card.getStatus() == CardStatus.BLOCKED && request.type() == BlockType.TEMPORARY) {
            throw ApiException.conflict("CARD_ALREADY_BLOCKED", "Card is already blocked");
        }
        Instant now = Times.now(clock);
        card.block(request.type(), request.reason(), now);
        Card replacement = null;
        if (request.type().permanent()) {
            replacement = issuance.issueCard(account, true, now);
            card.replacedBy(replacement.getId(), now);
        }
        Map<String, Object> payload = cardPayload(card);
        payload.put("blockType", request.type().name());
        if (replacement != null) {
            payload.put("replacementCardLast4", replacement.getLast4());
        }
        outbox.creditEvent("credit.card.blocked", "CARD", card.getId(), card.getCustomerUserId(), payload);
        audit.record(user.actor(), "CARD_BLOCK", "CARD", cardId, AuditService.SUCCESS, "type=" + request.type());
        return new BlockCardResponse(CardResponse.from(card), replacement == null ? null : CardResponse.from(replacement));
    }

    @Transactional
    public CardResponse unblock(Long cardId, AuthenticatedUser user) {
        Card card = cards.findByIdForUpdate(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(user, card.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        if (card.getStatus() != CardStatus.BLOCKED) {
            throw ApiException.conflict("CARD_NOT_BLOCKED", "Card is not blocked");
        }
        if (card.isPermanentlyBlocked()) {
            throw ApiException.unprocessable("CARD_PERMANENTLY_BLOCKED",
                    "Lost/stolen cards cannot be unblocked; use the replacement card");
        }
        card.unblock(properties.card().maxPinAttempts(), Times.now(clock));
        audit.record(user.actor(), "CARD_UNBLOCK", "CARD", cardId, AuditService.SUCCESS, null);
        return CardResponse.from(card);
    }

    private Card loadOwned(Long cardId, AuthenticatedUser user) {
        Card card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwnerOrManager(user, card.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card");
        return card;
    }

    private static Map<String, Object> cardPayload(Card card) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cardId", card.getId());
        payload.put("cardAccountId", card.getCardAccountId());
        payload.put("cardLast4", card.getLast4());
        payload.put("status", card.getStatus().name());
        return payload;
    }
}
