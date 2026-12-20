package com.finflow.credit.dispute;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.application.CardIssuanceService;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.SystemReferences;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.dispute.DisputeDtos.DisputeResponse;
import com.finflow.credit.dispute.DisputeDtos.OpenDisputeRequest;
import com.finflow.credit.dispute.DisputeDtos.ResolveDisputeRequest;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Chargeback-style disputes with a provisional credit while under investigation. */
@Service
public class DisputeService {

    private final DisputeRepository disputes;
    private final CardRepository cards;
    private final CardAccountRepository accounts;
    private final CardTransactionRepository transactions;
    private final CardIssuanceService issuance;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public DisputeService(DisputeRepository disputes, CardRepository cards, CardAccountRepository accounts,
                          CardTransactionRepository transactions, CardIssuanceService issuance, OutboxService outbox,
                          AuditService audit, CreditProperties properties, Clock clock) {
        this.disputes = disputes;
        this.cards = cards;
        this.accounts = accounts;
        this.transactions = transactions;
        this.issuance = issuance;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public DisputeResponse open(Long cardId, Long transactionId, OpenDisputeRequest request, AuthenticatedUser user) {
        Card card = cards.findById(cardId).orElseThrow(() -> ApiException.notFound("Card"));
        Permissions.requireOwner(user, card.getCustomerUserId(), "Card");
        CardAccount account = accounts.findByIdForUpdate(card.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        CardTransaction txn = transactions.findById(transactionId)
                .filter(t -> t.getCardAccountId().equals(account.getId()))
                .orElseThrow(() -> ApiException.notFound("Card transaction"));
        if (txn.getType() != CardTransactionType.PURCHASE) {
            throw ApiException.unprocessable("NOT_DISPUTABLE", "Only purchases can be disputed");
        }
        Instant now = Times.now(clock);
        if (txn.getPostedAt().plus(Duration.ofDays(properties.card().disputeWindowDays())).isBefore(now)) {
            throw ApiException.unprocessable("DISPUTE_WINDOW_EXPIRED",
                    "Disputes must be raised within " + properties.card().disputeWindowDays() + " days");
        }
        if (disputes.existsByCardTransactionId(transactionId)) {
            throw ApiException.conflict("DISPUTE_EXISTS", "This transaction is already disputed");
        }
        BigDecimal refunded = transactions.sumByOriginalAndType(txn.getId(), CardTransactionType.REFUND);
        BigDecimal disputable = Money.of(txn.getAmount().subtract(refunded));
        BigDecimal amount = request.amount() == null ? disputable : Money.positive(request.amount(), "amount");
        if (amount.signum() <= 0 || amount.compareTo(disputable) > 0) {
            throw ApiException.unprocessable("DISPUTE_AMOUNT_INVALID",
                    "Dispute amount must be positive and at most the unrefunded purchase amount");
        }
        Dispute dispute = disputes.saveAndFlush(new Dispute(account.getId(), txn.getId(), account.getCustomerUserId(),
                amount, account.getCurrency(), request.reason(), now));
        account.credit(amount, now);
        CardTransaction credit = transactions.save(new CardTransaction(account, cardId,
                CardTransactionType.DISPUTE_CREDIT, amount, txn.getMerchantName(), txn.getMerchantCategory(),
                SystemReferences.disputeCredit(dispute.getId()), txn.getId(),
                "Provisional credit for dispute " + dispute.getId(), now, now));
        dispute.provisionalCredit(credit.getId(), now);
        publish("credit.dispute.opened", dispute, account);
        audit.record(user.actor(), "DISPUTE_OPENED", "DISPUTE", dispute.getId(), AuditService.SUCCESS,
                "amount=" + amount.toPlainString());
        return DisputeResponse.from(dispute);
    }

    @Transactional
    public DisputeResponse resolve(Long disputeId, ResolveDisputeRequest request, AuthenticatedUser employee) {
        Dispute snapshot = disputes.findById(disputeId).orElseThrow(() -> ApiException.notFound("Dispute"));
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Dispute dispute = disputes.findByIdForUpdate(disputeId).orElseThrow(() -> ApiException.notFound("Dispute"));
        if (dispute.getStatus() != Dispute.Status.OPEN) {
            throw ApiException.conflict("DISPUTE_ALREADY_RESOLVED", "Dispute is already " + dispute.getStatus());
        }
        Instant now = Times.now(clock);
        if (request.outcome() == Dispute.Outcome.WON) {
            dispute.resolveWon(request.note(), employee.userId(), now);
        } else {
            account.debit(dispute.getAmount(), now);
            CardTransaction reversal = transactions.save(new CardTransaction(account, null,
                    CardTransactionType.DISPUTE_REVERSAL, dispute.getAmount(), null, null,
                    SystemReferences.disputeReversal(dispute.getId()), dispute.getCardTransactionId(),
                    "Dispute " + dispute.getId() + " resolved in merchant's favour", now, now));
            dispute.resolveLost(reversal.getId(), request.note(), employee.userId(), now);
        }
        publish("credit.dispute.resolved", dispute, account);
        audit.record(employee.actor(), "DISPUTE_RESOLVED", "DISPUTE", dispute.getId(), AuditService.SUCCESS,
                "outcome=" + request.outcome());
        return DisputeResponse.from(dispute);
    }

    @Transactional(readOnly = true)
    public DisputeResponse get(Long disputeId, AuthenticatedUser user) {
        Dispute dispute = disputes.findById(disputeId).orElseThrow(() -> ApiException.notFound("Dispute"));
        Permissions.requireOwnerOrManager(user, dispute.getCustomerUserId(), Permissions.CARDS_MANAGE, "Dispute");
        return DisputeResponse.from(dispute);
    }

    @Transactional(readOnly = true)
    public CursorPage<DisputeResponse> list(AuthenticatedUser user, Dispute.Status status, Integer limit, String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.CARDS_MANAGE) ? null : user.userId();
        List<Dispute> rows = disputes.page(owner, status, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, DisputeResponse::from, Dispute::getCreatedAt, Dispute::getId);
    }

    private void publish(String eventType, Dispute dispute, CardAccount account) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("disputeId", dispute.getId());
        payload.put("cardAccountId", account.getId());
        payload.put("cardLast4", issuance.currentLast4(account.getId()));
        payload.put("transactionId", dispute.getCardTransactionId());
        payload.put("amount", dispute.getAmount());
        payload.put("currency", dispute.getCurrency());
        payload.put("status", dispute.getStatus().name());
        outbox.creditEvent(eventType, "DISPUTE", dispute.getId(), dispute.getCustomerUserId(), payload);
    }
}
