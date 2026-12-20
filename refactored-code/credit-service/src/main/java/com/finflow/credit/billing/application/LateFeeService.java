package com.finflow.credit.billing.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.billing.domain.BillingCalculator;
import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.domain.StatementStatus;
import com.finflow.credit.billing.persistence.BillingStatementRepository;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.SystemReferences;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.Times;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

/** Charges the slab late fee once per statement whose minimum due is unpaid after the due date. */
@Service
public class LateFeeService {

    private final BillingStatementRepository statements;
    private final CardAccountRepository accounts;
    private final CardTransactionRepository transactions;
    private final StatementGenerator statementGenerator;
    private final AuditService audit;
    private final Clock clock;

    public LateFeeService(BillingStatementRepository statements, CardAccountRepository accounts,
                          CardTransactionRepository transactions, StatementGenerator statementGenerator,
                          AuditService audit, Clock clock) {
        this.statements = statements;
        this.accounts = accounts;
        this.transactions = transactions;
        this.statementGenerator = statementGenerator;
        this.audit = audit;
        this.clock = clock;
    }

    /** @return true when a fee was posted. */
    @Transactional
    public boolean chargeIfOverdue(Long statementId, LocalDate asOf) {
        BillingStatement snapshot = statements.findById(statementId).orElse(null);
        if (snapshot == null) {
            return false;
        }
        CardAccount account = accounts.findByIdForUpdate(snapshot.getCardAccountId()).orElse(null);
        BillingStatement statement = statements.findById(statementId).orElse(null);
        if (account == null || statement == null || statement.getStatus() != StatementStatus.OPEN
                || statement.getLateFeeChargedAt() != null || !statement.getDueDate().isBefore(asOf)
                || statement.minimumOutstanding().signum() <= 0) {
            return false;
        }
        Instant now = Times.now(clock);
        BigDecimal fee = BillingCalculator.lateFee(statement.getTotalDue());
        statement.markLateFeeCharged(now);
        if (fee.signum() <= 0) {
            return false;
        }
        String reference = SystemReferences.lateFee(statementId);
        if (transactions.findByCardAccountIdAndMerchantReference(account.getId(), reference).isPresent()) {
            return false;
        }
        account.debit(fee, now);
        transactions.save(new CardTransaction(account, null, CardTransactionType.LATE_FEE, fee, null, null, reference,
                null, "Late payment fee for statement " + statement.getStatementDate(), now, now));
        statementGenerator.publishFee(account, "LATE_FEE", fee, statementId);
        audit.record(AuditService.SYSTEM, "LATE_FEE_CHARGED", "CARD_ACCOUNT", account.getId(), AuditService.SUCCESS,
                "statementId=" + statementId + ",fee=" + fee.toPlainString());
        return true;
    }
}
