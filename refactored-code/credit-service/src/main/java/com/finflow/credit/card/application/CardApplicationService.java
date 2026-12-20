package com.finflow.credit.card.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardApplication;
import com.finflow.credit.card.domain.CardApplicationStatus;
import com.finflow.credit.card.domain.CardDecisionPolicy;
import com.finflow.credit.card.domain.ProductTier;
import com.finflow.credit.card.dto.ApproveApplicationRequest;
import com.finflow.credit.card.dto.CardApplicationRequest;
import com.finflow.credit.card.dto.CardApplicationResponse;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.RejectRequest;
import com.finflow.credit.card.persistence.CardApplicationRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.customer.CustomerGate;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.scoring.CreditScoreRecord;
import com.finflow.credit.scoring.CreditScoreRepository;
import com.finflow.credit.scoring.CreditScoringEngine;
import com.finflow.credit.scoring.CreditScoringEngine.ScoreResult;
import com.finflow.credit.scoring.CreditScoringEngine.ScoringInput;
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

/** Application intake → synchronous simulated bureau scoring → decision → (auto) issuance. */
@Service
public class CardApplicationService {

    private final CardApplicationRepository applications;
    private final CardRepository cards;
    private final CreditScoreRepository scores;
    private final CustomerGate customerGate;
    private final CardIssuanceService issuance;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public CardApplicationService(CardApplicationRepository applications, CardRepository cards,
                                  CreditScoreRepository scores, CustomerGate customerGate,
                                  CardIssuanceService issuance, OutboxService outbox, AuditService audit,
                                  CreditProperties properties, Clock clock) {
        this.applications = applications;
        this.cards = cards;
        this.scores = scores;
        this.customerGate = customerGate;
        this.issuance = issuance;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public CardApplicationResponse apply(CardApplicationRequest request, AuthenticatedUser user) {
        CustomerGate.CustomerSnapshot customer = customerGate.requireEligible(user);
        if (applications.existsByCustomerUserIdAndStatus(user.userId(), CardApplicationStatus.MANUAL_REVIEW)) {
            throw ApiException.conflict("APPLICATION_PENDING_REVIEW", "An application is already awaiting review");
        }
        String currency = request.currency() == null ? properties.currency() : request.currency();
        if (!properties.currency().equals(currency)) {
            throw ApiException.unprocessable("CURRENCY_NOT_SUPPORTED", "Only " + properties.currency() + " cards are offered");
        }
        Instant now = Times.now(clock);
        int age = CreditScoringEngine.ageOn(request.dateOfBirth(), Times.today(clock));
        ScoringInput input = new ScoringInput(Money.of(request.annualIncome()),
                Money.of(request.existingMonthlyObligations()), request.employmentType(), age, customer.kycVerified());
        ScoreResult result = CreditScoringEngine.score(input);
        CreditScoreRecord scoreRecord = scores.save(new CreditScoreRecord(user.userId(),
                CreditScoreRecord.Purpose.CARD_APPLICATION, input, result, now));
        CardDecisionPolicy.CardDecision decision = CardDecisionPolicy.decide(input, result, Money.of(request.requestedLimit()));

        CardApplication application = applications.save(new CardApplication(user.userId(), input.annualIncome(),
                request.employmentType(), age, input.monthlyObligations(), Money.of(request.requestedLimit()), currency,
                scoreRecord.getId(), result.score(), decision, now));

        Map<String, Object> submitted = new LinkedHashMap<>();
        submitted.put("applicationId", application.getId());
        submitted.put("requestedLimit", application.getRequestedLimit());
        submitted.put("currency", currency);
        outbox.creditEvent("credit.card.application-submitted", "CARD_APPLICATION", application.getId(),
                user.userId(), submitted);

        CardResponse card = null;
        if (decision.status() == CardApplicationStatus.APPROVED) {
            Card issued = issuance.openAccountAndIssue(application, now);
            card = CardResponse.from(issued);
            publishApproved(application);
        } else if (decision.status() == CardApplicationStatus.REJECTED) {
            publishRejected(application);
        }
        audit.record(user.actor(), "CARD_APPLICATION_SUBMITTED", "CARD_APPLICATION", application.getId(),
                AuditService.SUCCESS, "status=" + application.getStatus() + ",score=" + result.score()
                        + ",reason=" + decision.reason());
        return CardApplicationResponse.from(application, card);
    }

    @Transactional
    public CardApplicationResponse approve(Long applicationId, ApproveApplicationRequest request, AuthenticatedUser employee) {
        CardApplication application = applications.findByIdForUpdate(applicationId)
                .orElseThrow(() -> ApiException.notFound("Card application"));
        if (application.getStatus() != CardApplicationStatus.MANUAL_REVIEW) {
            throw ApiException.conflict("APPLICATION_NOT_REVIEWABLE",
                    "Only MANUAL_REVIEW applications can be approved (status=" + application.getStatus() + ")");
        }
        ProductTier tier = request != null && request.productTier() != null ? request.productTier()
                : (application.getProductTier() != null ? application.getProductTier() : ProductTier.CLASSIC);
        BigDecimal limit = request != null && request.creditLimit() != null ? Money.of(request.creditLimit())
                : application.getApprovedLimit();
        if (limit == null || limit.compareTo(CardDecisionPolicy.MIN_LIMIT) < 0) {
            throw ApiException.unprocessable("LIMIT_BELOW_MINIMUM", "creditLimit must be at least 10000");
        }
        if (limit.compareTo(tier.limitCap()) > 0 || limit.compareTo(properties.card().maxCreditLimit()) > 0) {
            throw ApiException.unprocessable("LIMIT_ABOVE_TIER_CAP", "creditLimit exceeds the " + tier + " cap");
        }
        Instant now = Times.now(clock);
        application.approve(tier, limit, employee.userId(), now);
        Card card = issuance.openAccountAndIssue(application, now);
        publishApproved(application);
        audit.record(employee.actor(), "CARD_APPLICATION_APPROVED", "CARD_APPLICATION", application.getId(),
                AuditService.SUCCESS, "tier=" + tier + ",limit=" + limit.toPlainString());
        return CardApplicationResponse.from(application, CardResponse.from(card));
    }

    @Transactional
    public CardApplicationResponse reject(Long applicationId, RejectRequest request, AuthenticatedUser employee) {
        CardApplication application = applications.findByIdForUpdate(applicationId)
                .orElseThrow(() -> ApiException.notFound("Card application"));
        if (application.getStatus() != CardApplicationStatus.MANUAL_REVIEW) {
            throw ApiException.conflict("APPLICATION_NOT_REVIEWABLE",
                    "Only MANUAL_REVIEW applications can be rejected (status=" + application.getStatus() + ")");
        }
        application.reject(request.reason(), employee.userId(), Times.now(clock));
        publishRejected(application);
        audit.record(employee.actor(), "CARD_APPLICATION_REJECTED", "CARD_APPLICATION", application.getId(),
                AuditService.SUCCESS, null);
        return CardApplicationResponse.from(application, null);
    }

    @Transactional(readOnly = true)
    public CardApplicationResponse get(Long applicationId, AuthenticatedUser user) {
        CardApplication application = applications.findById(applicationId)
                .orElseThrow(() -> ApiException.notFound("Card application"));
        Permissions.requireOwnerOrManager(user, application.getCustomerUserId(), Permissions.CARDS_MANAGE,
                "Card application");
        CardResponse card = application.getCardAccountId() == null ? null
                : cards.findFirstByCardAccountIdOrderByIdDesc(application.getCardAccountId())
                .map(CardResponse::from).orElse(null);
        return CardApplicationResponse.from(application, card);
    }

    /** Customers see their own applications; cards:manage sees all (review queue via status=MANUAL_REVIEW). */
    @Transactional(readOnly = true)
    public CursorPage<CardApplicationResponse> list(AuthenticatedUser user, CardApplicationStatus status,
                                                    Integer limit, String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.CARDS_MANAGE) ? null : user.userId();
        List<CardApplication> rows = applications.page(owner, status, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, a -> CardApplicationResponse.from(a, null),
                CardApplication::getCreatedAt, CardApplication::getId);
    }

    private void publishApproved(CardApplication application) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("applicationId", application.getId());
        payload.put("cardAccountId", application.getCardAccountId());
        payload.put("productTier", application.getProductTier().name());
        payload.put("creditLimit", application.getApprovedLimit());
        payload.put("apr", application.getApr());
        payload.put("cardLast4", issuance.currentLast4(application.getCardAccountId()));
        outbox.creditEvent("credit.card.application-approved", "CARD_APPLICATION", application.getId(),
                application.getCustomerUserId(), payload);
    }

    private void publishRejected(CardApplication application) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("applicationId", application.getId());
        payload.put("reason", application.getDecisionReason());
        outbox.creditEvent("credit.card.application-rejected", "CARD_APPLICATION", application.getId(),
                application.getCustomerUserId(), payload);
    }
}
