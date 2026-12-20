package com.finflow.credit.billing.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.billing.domain.BillingCalculator;
import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.domain.StatementLine;
import com.finflow.credit.billing.persistence.BillingStatementRepository;
import com.finflow.credit.billing.persistence.StatementLineRepository;
import com.finflow.credit.card.application.CardIssuanceService;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardAccountStatus;
import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.Direction;
import com.finflow.credit.card.domain.SystemReferences;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.messaging.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Cuts one statement for one card account, in its own transaction, under the account row lock. Idempotent. */
@Service
public class StatementGenerator {

    private static final Logger log = LoggerFactory.getLogger(StatementGenerator.class);

    private final CardAccountRepository accounts;
    private final CardTransactionRepository transactions;
    private final BillingStatementRepository statements;
    private final StatementLineRepository lines;
    private final CardIssuanceService issuance;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public StatementGenerator(CardAccountRepository accounts, CardTransactionRepository transactions,
                              BillingStatementRepository statements, StatementLineRepository lines,
                              CardIssuanceService issuance, OutboxService outbox, AuditService audit,
                              CreditProperties properties, Clock clock) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.statements = statements;
        this.lines = lines;
        this.issuance = issuance;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return the new statement id, or empty when already generated / nothing to bill / account not billable. */
    @Transactional
    public Optional<Long> generate(Long accountId, LocalDate statementDate) {
        CardAccount account = accounts.findByIdForUpdate(accountId).orElse(null);
        if (account == null || account.getStatus() == CardAccountStatus.CLOSED) {
            return Optional.empty();
        }
        if (statements.findByCardAccountIdAndStatementDate(accountId, statementDate).isPresent()) {
            return Optional.empty();
        }
        Optional<BillingStatement> previous = statements
                .findFirstByCardAccountIdAndStatementDateLessThanOrderByStatementDateDesc(accountId, statementDate);
        LocalDate periodStart = previous.map(p -> p.getStatementDate().plusDays(1)).orElse(account.getOpenedOn());
        if (periodStart.isAfter(statementDate)) {
            return Optional.empty();
        }
        BigDecimal opening = previous.map(BillingStatement::getClosingBalance).orElse(Money.ZERO);
        Instant cutOff = Times.endExclusive(statementDate, clock);
        List<CardTransaction> postings = new ArrayList<>(transactions.findUnbilled(accountId, cutOff));

        Instant now = Times.now(clock);
        BigDecimal interest = Money.ZERO;
        if (previous.isPresent() && previous.get().getTotalDue().signum() > 0 && !previous.get().paidInFull()) {
            List<BillingCalculator.DailyPosting> daily = postings.stream()
                    .map(t -> new BillingCalculator.DailyPosting(Times.dateOf(t.getPostedAt(), clock), t.signedAmount()))
                    .toList();
            BigDecimal dailySum = BillingCalculator.dailyBalanceSum(opening, daily, periodStart, statementDate);
            interest = BillingCalculator.interest(dailySum, account.getApr());
            if (interest.signum() > 0) {
                account.debit(interest, now);
                CardTransaction interestTxn = transactions.save(new CardTransaction(account, null,
                        CardTransactionType.INTEREST, interest, null, null,
                        SystemReferences.interest(accountId, statementDate), null,
                        "Finance charges " + periodStart + " to " + statementDate, cutOff.minusMillis(1), now));
                postings.add(interestTxn);
            }
        }
        if (opening.signum() == 0 && postings.isEmpty()) {
            return Optional.empty();
        }

        BigDecimal credits = Money.ZERO;
        BigDecimal debits = Money.ZERO;
        BigDecimal fees = Money.ZERO;
        for (CardTransaction t : postings) {
            if (t.getDirection() == Direction.CREDIT) {
                credits = credits.add(t.getAmount());
            } else if (t.getType() == CardTransactionType.LATE_FEE) {
                fees = fees.add(t.getAmount());
            } else if (t.getType() != CardTransactionType.INTEREST) {
                debits = debits.add(t.getAmount());
            }
        }
        BigDecimal closing = opening.subtract(credits).add(debits).add(fees).add(interest);
        BigDecimal totalDue = Money.max(Money.of(closing), Money.ZERO);
        BigDecimal minimumDue = BillingCalculator.minimumDue(totalDue, properties.billing().minimumDuePercent(),
                properties.billing().minimumDueFloor());
        LocalDate dueDate = BillingCalculator.dueDate(statementDate, properties.billing().dueDays());

        BillingStatement statement = statements.save(new BillingStatement(accountId, account.getCustomerUserId(),
                account.getCurrency(), statementDate, periodStart, opening, credits, debits, fees, interest, minimumDue,
                dueDate, now));
        for (CardTransaction t : postings) {
            t.assignStatement(statement.getId());
            lines.save(new StatementLine(statement.getId(), t));
        }
        account.onStatement(statement.getClosingBalance(), statementDate, now);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("statementId", statement.getId());
        payload.put("cardAccountId", accountId);
        payload.put("cardLast4", issuance.currentLast4(accountId));
        payload.put("statementDate", statementDate.toString());
        payload.put("totalDue", statement.getTotalDue());
        payload.put("minimumDue", statement.getMinimumDue());
        payload.put("dueDate", dueDate.toString());
        payload.put("currency", account.getCurrency());
        outbox.creditEvent("credit.statement.generated", "CARD_ACCOUNT", accountId, account.getCustomerUserId(), payload);
        if (interest.signum() > 0) {
            publishFee(account, "INTEREST", interest, statement.getId());
        }
        audit.record(AuditService.SYSTEM, "STATEMENT_GENERATED", "CARD_ACCOUNT", accountId, AuditService.SUCCESS,
                "statementId=" + statement.getId() + ",totalDue=" + statement.getTotalDue().toPlainString());
        log.info("Statement {} generated for card account {} totalDue={} minimumDue={}", statement.getId(), accountId,
                statement.getTotalDue(), statement.getMinimumDue());
        return Optional.of(statement.getId());
    }

    /** Emits {@code credit.fee.charged}; must be called inside the posting transaction. */
    public void publishFee(CardAccount account, String feeType, BigDecimal amount, Long statementId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cardAccountId", account.getId());
        payload.put("cardLast4", issuance.currentLast4(account.getId()));
        payload.put("feeType", feeType);
        payload.put("amount", amount);
        payload.put("currency", account.getCurrency());
        payload.put("statementId", statementId);
        outbox.creditEvent("credit.fee.charged", "CARD_ACCOUNT", account.getId(), account.getCustomerUserId(), payload);
    }
}
