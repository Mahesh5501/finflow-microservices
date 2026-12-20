package com.finflow.credit.billing.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.banking.BankReplyParticipant;
import com.finflow.credit.banking.BankRequest;
import com.finflow.credit.banking.BankingCommandService;
import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.domain.CardPayment;
import com.finflow.credit.billing.dto.CardPaymentRequest;
import com.finflow.credit.billing.dto.CardPaymentResponse;
import com.finflow.credit.billing.persistence.BillingStatementRepository;
import com.finflow.credit.billing.persistence.CardPaymentRepository;
import com.finflow.credit.card.application.CardIssuanceService;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.SystemReferences;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Card bill payment saga: PENDING card_payment + {@code banking.credit-debit.requested} (CARD_PAYMENT) →
 * core-banking reply → apply (reduce outstanding, restore available credit) or mark FAILED.
 */
@Service
public class CardPaymentService implements BankReplyParticipant {

    private static final Logger log = LoggerFactory.getLogger(CardPaymentService.class);

    private final CardPaymentRepository payments;
    private final CardAccountRepository accounts;
    private final CardTransactionRepository transactions;
    private final BillingStatementRepository statements;
    private final BankingCommandService bankingCommands;
    private final CardIssuanceService issuance;
    private final OutboxService outbox;
    private final AuditService audit;
    private final Clock clock;

    public CardPaymentService(CardPaymentRepository payments, CardAccountRepository accounts,
                              CardTransactionRepository transactions, BillingStatementRepository statements,
                              BankingCommandService bankingCommands, CardIssuanceService issuance,
                              OutboxService outbox, AuditService audit, Clock clock) {
        this.payments = payments;
        this.accounts = accounts;
        this.transactions = transactions;
        this.statements = statements;
        this.bankingCommands = bankingCommands;
        this.issuance = issuance;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public CardPaymentResponse initiate(Long accountId, CardPaymentRequest request, AuthenticatedUser user) {
        CardAccount account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> ApiException.notFound("Card account"));
        Permissions.requireOwner(user, account.getCustomerUserId(), "Card account");
        Optional<BillingStatement> latest = statements.findFirstByCardAccountIdOrderByStatementDateDesc(accountId);
        BigDecimal pending = Money.of(payments.sumByStatus(accountId, CardPayment.Status.PENDING));
        BigDecimal payable = Money.of(account.getOutstanding().subtract(pending));

        BigDecimal amount = switch (request.paymentType()) {
            case MINIMUM -> {
                BillingStatement statement = latest.orElseThrow(() ->
                        ApiException.unprocessable("NO_STATEMENT", "No statement has been generated yet"));
                yield Money.min(statement.minimumOutstanding(), payable);
            }
            case FULL -> payable;
            case CUSTOM -> {
                if (request.amount() == null) {
                    throw ApiException.badRequest("AMOUNT_REQUIRED", "amount is required for CUSTOM payments");
                }
                BigDecimal custom = Money.positive(request.amount(), "amount");
                if (custom.compareTo(payable) > 0) {
                    throw ApiException.unprocessable("PAYMENT_EXCEEDS_OUTSTANDING",
                            "Amount exceeds the outstanding balance (including pending payments)");
                }
                yield custom;
            }
        };
        if (amount.signum() <= 0) {
            throw ApiException.unprocessable("NOTHING_DUE", "There is nothing to pay");
        }
        Instant now = Times.now(clock);
        CardPayment payment = payments.save(new CardPayment(accountId, account.getCustomerUserId(),
                latest.map(BillingStatement::getId).orElse(null), request.sourceAccountId(), request.paymentType(),
                amount, account.getCurrency(), now));
        BankRequest bankRequest = bankingCommands.requestDebit(BankRequest.ReferenceType.CARD_PAYMENT, payment.getId(),
                request.sourceAccountId(), account.getCustomerUserId(), amount, account.getCurrency());
        payment.attachBankRequest(bankRequest.getRequestId(), now);
        audit.record(user.actor(), "CARD_PAYMENT_INITIATED", "CARD_PAYMENT", payment.getId(), AuditService.SUCCESS,
                "amount=" + amount.toPlainString() + ",type=" + request.paymentType());
        return CardPaymentResponse.from(payment);
    }

    @Override
    public BankRequest.ReferenceType referenceType() {
        return BankRequest.ReferenceType.CARD_PAYMENT;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBankReply(BankRequest request, boolean success, String failureReason) {
        CardPayment snapshot = payments.findById(request.getReferenceId()).orElse(null);
        if (snapshot == null) {
            log.warn("Bank reply for unknown card payment {}", request.getReferenceId());
            return;
        }
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId())
                .orElseThrow(() -> new IllegalStateException("Card account missing for payment " + snapshot.getId()));
        CardPayment payment = payments.findByIdForUpdate(snapshot.getId()).orElseThrow();
        if (payment.getStatus() != CardPayment.Status.PENDING) {
            return;
        }
        Instant now = Times.now(clock);
        if (!success) {
            payment.fail(failureReason == null ? "DEBIT_FAILED" : failureReason, now);
            audit.record(AuditService.SYSTEM, "CARD_PAYMENT_FAILED", "CARD_PAYMENT", payment.getId(),
                    AuditService.FAILURE, payment.getFailureReason());
            return;
        }
        BigDecimal amount = payment.getAmount();
        account.applyPayment(amount, now);
        transactions.save(new CardTransaction(account, null, CardTransactionType.PAYMENT, amount, null, null,
                SystemReferences.payment(payment.getId()), null, "Payment received - thank you", now, now));
        statements.findFirstByCardAccountIdOrderByStatementDateDesc(account.getId())
                .ifPresent(statement -> statement.applyPayment(amount, now));
        payment.complete(now);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paymentId", payment.getId());
        payload.put("cardAccountId", account.getId());
        payload.put("cardLast4", issuance.currentLast4(account.getId()));
        payload.put("amount", amount);
        payload.put("currency", payment.getCurrency());
        payload.put("outstanding", account.getOutstanding());
        payload.put("availableCredit", account.getAvailableCredit());
        outbox.creditEvent("credit.payment.received", "CARD_ACCOUNT", account.getId(), account.getCustomerUserId(),
                payload);
        audit.record(AuditService.SYSTEM, "CARD_PAYMENT_APPLIED", "CARD_PAYMENT", payment.getId(),
                AuditService.SUCCESS, "amount=" + amount.toPlainString());
    }

    @Transactional(readOnly = true)
    public CardPaymentResponse get(Long paymentId, AuthenticatedUser user) {
        CardPayment payment = payments.findById(paymentId).orElseThrow(() -> ApiException.notFound("Card payment"));
        Permissions.requireOwnerOrManager(user, payment.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card payment");
        return CardPaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public CursorPage<CardPaymentResponse> list(Long accountId, AuthenticatedUser user, Integer limit, String cursor) {
        CardAccount account = accounts.findById(accountId).orElseThrow(() -> ApiException.notFound("Card account"));
        Permissions.requireOwnerOrManager(user, account.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card account");
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        List<CardPayment> rows = payments.page(accountId, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, CardPaymentResponse::from, CardPayment::getCreatedAt, CardPayment::getId);
    }
}
