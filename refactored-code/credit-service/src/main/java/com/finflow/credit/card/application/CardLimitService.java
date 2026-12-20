package com.finflow.credit.card.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardAccountStatus;
import com.finflow.credit.card.domain.CardLimitRequest;
import com.finflow.credit.card.domain.LimitRequestStatus;
import com.finflow.credit.card.dto.LimitChangeRequest;
import com.finflow.credit.card.dto.LimitDecisionRequest;
import com.finflow.credit.card.dto.LimitRequestResponse;
import com.finflow.credit.card.dto.RejectRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardLimitRequestRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Customer-initiated credit limit changes, decided by an employee (cards:manage). */
@Service
public class CardLimitService {

    private final CardLimitRequestRepository requests;
    private final CardRepository cards;
    private final CardAccountRepository accounts;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public CardLimitService(CardLimitRequestRepository requests, CardRepository cards, CardAccountRepository accounts,
                            AuditService audit, CreditProperties properties, Clock clock) {
        this.requests = requests;
        this.cards = cards;
        this.accounts = accounts;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public LimitRequestResponse request(Long cardId, LimitChangeRequest request, AuthenticatedUser user) {
        Card card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwner(user, card.getCustomerUserId(), "Card");
        CardAccount account = accounts.findByIdForUpdate(card.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        if (account.getStatus() == CardAccountStatus.CLOSED) {
            throw ApiException.unprocessable("ACCOUNT_CLOSED", "Card account is closed");
        }
        BigDecimal requested = Money.of(request.requestedLimit());
        if (requested.compareTo(account.getCreditLimit()) == 0) {
            throw ApiException.unprocessable("LIMIT_UNCHANGED", "Requested limit equals the current limit");
        }
        if (requested.compareTo(properties.card().maxCreditLimit()) > 0) {
            throw ApiException.unprocessable("LIMIT_ABOVE_MAXIMUM", "Requested limit exceeds the product maximum");
        }
        if (requests.existsByCardAccountIdAndStatus(account.getId(), LimitRequestStatus.PENDING)) {
            throw ApiException.conflict("LIMIT_REQUEST_PENDING", "A limit change request is already pending");
        }
        CardLimitRequest saved = requests.save(new CardLimitRequest(account.getId(), account.getCustomerUserId(),
                account.getCreditLimit(), requested, request.reason(), Times.now(clock)));
        audit.record(user.actor(), "LIMIT_CHANGE_REQUESTED", "CARD_ACCOUNT", account.getId(), AuditService.SUCCESS,
                "requested=" + requested.toPlainString());
        return LimitRequestResponse.from(saved);
    }

    @Transactional
    public LimitRequestResponse approve(Long requestId, LimitDecisionRequest decision, AuthenticatedUser employee) {
        CardLimitRequest snapshot = requests.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("Limit request"));
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        CardLimitRequest request = requests.findByIdForUpdate(requestId)
                .orElseThrow(() -> ApiException.notFound("Limit request"));
        requirePending(request);
        BigDecimal approved = decision != null && decision.approvedLimit() != null
                ? Money.of(decision.approvedLimit()) : request.getRequestedLimit();
        if (approved.compareTo(account.getOutstanding()) < 0) {
            throw ApiException.unprocessable("LIMIT_BELOW_OUTSTANDING", "New limit cannot be below the outstanding balance");
        }
        if (approved.compareTo(properties.card().maxCreditLimit()) > 0) {
            throw ApiException.unprocessable("LIMIT_ABOVE_MAXIMUM", "Approved limit exceeds the product maximum");
        }
        Instant now = Times.now(clock);
        BigDecimal previous = account.getCreditLimit();
        account.changeLimit(approved, now);
        request.approve(approved, decision == null ? null : decision.note(), employee.userId(), now);
        audit.record(employee.actor(), "LIMIT_CHANGE_APPROVED", "CARD_ACCOUNT", account.getId(), AuditService.SUCCESS,
                "from=" + previous.toPlainString() + ",to=" + approved.toPlainString());
        return LimitRequestResponse.from(request);
    }

    @Transactional
    public LimitRequestResponse reject(Long requestId, RejectRequest decision, AuthenticatedUser employee) {
        CardLimitRequest request = requests.findByIdForUpdate(requestId)
                .orElseThrow(() -> ApiException.notFound("Limit request"));
        requirePending(request);
        request.reject(decision.reason(), employee.userId(), Times.now(clock));
        audit.record(employee.actor(), "LIMIT_CHANGE_REJECTED", "CARD_ACCOUNT", request.getCardAccountId(),
                AuditService.SUCCESS, null);
        return LimitRequestResponse.from(request);
    }

    @Transactional(readOnly = true)
    public CursorPage<LimitRequestResponse> list(AuthenticatedUser user, LimitRequestStatus status, Integer limit,
                                                 String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.CARDS_MANAGE) ? null : user.userId();
        List<CardLimitRequest> rows = requests.page(owner, status, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, LimitRequestResponse::from, CardLimitRequest::getCreatedAt,
                CardLimitRequest::getId);
    }

    private static void requirePending(CardLimitRequest request) {
        if (request.getStatus() != LimitRequestStatus.PENDING) {
            throw ApiException.conflict("LIMIT_REQUEST_DECIDED", "Limit request was already " + request.getStatus());
        }
    }
}
