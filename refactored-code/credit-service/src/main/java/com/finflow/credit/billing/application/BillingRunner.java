package com.finflow.credit.billing.application;

import com.finflow.credit.billing.domain.StatementStatus;
import com.finflow.credit.billing.dto.BillingRunResponse;
import com.finflow.credit.billing.persistence.BillingStatementRepository;
import com.finflow.credit.card.domain.CardAccountStatus;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.common.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;

/**
 * Daily billing cycle: statements for accounts whose cycle day is today, then late fees for overdue statements.
 * Each account / statement runs in its own transaction so one failure does not block the batch; re-runs are safe
 * (unique statement per account+date, deterministic fee references).
 */
@Component
public class BillingRunner {

    private static final Logger log = LoggerFactory.getLogger(BillingRunner.class);

    private final CardAccountRepository accounts;
    private final BillingStatementRepository statements;
    private final StatementGenerator generator;
    private final LateFeeService lateFees;
    private final Clock clock;

    public BillingRunner(CardAccountRepository accounts, BillingStatementRepository statements,
                         StatementGenerator generator, LateFeeService lateFees, Clock clock) {
        this.accounts = accounts;
        this.statements = statements;
        this.generator = generator;
        this.lateFees = lateFees;
        this.clock = clock;
    }

    @Scheduled(cron = "${finflow.lending.billing.cron:0 30 0 * * *}", zone = "${finflow.lending.zone:Asia/Kolkata}")
    public void scheduledRun() {
        BillingRunResponse result = run(Times.today(clock), null);
        log.info("Billing run asOf={} statements={} lateFees={} failures={}", result.asOf(),
                result.statementsGenerated(), result.lateFeesCharged(), result.failures());
    }

    /**
     * @param cardAccountId when set, forces a statement for that account on {@code asOf} regardless of cycle day
     *                      (admin / testing); otherwise accounts whose cycle day equals {@code asOf}'s day.
     */
    public BillingRunResponse run(LocalDate asOf, Long cardAccountId) {
        List<Long> accountIds = cardAccountId != null
                ? List.of(cardAccountId)
                : accounts.findIdsForCycle(asOf.getDayOfMonth(),
                EnumSet.of(CardAccountStatus.ACTIVE, CardAccountStatus.BLOCKED));
        int generated = 0;
        int failures = 0;
        for (Long accountId : accountIds) {
            try {
                if (generator.generate(accountId, asOf).isPresent()) {
                    generated++;
                }
            } catch (RuntimeException ex) {
                failures++;
                log.error("Statement generation failed for card account {}", accountId, ex);
            }
        }
        int fees = 0;
        for (Long statementId : statements.findLateFeeCandidates(asOf, StatementStatus.OPEN)) {
            try {
                if (lateFees.chargeIfOverdue(statementId, asOf)) {
                    fees++;
                }
            } catch (RuntimeException ex) {
                failures++;
                log.error("Late fee failed for statement {}", statementId, ex);
            }
        }
        return new BillingRunResponse(asOf, generated, fees, failures);
    }
}
