package com.finflow.credit.loan.application;

import com.finflow.credit.common.Times;
import com.finflow.credit.loan.domain.LoanInstallment;
import com.finflow.credit.loan.dto.LoanDtos.OverdueRunResponse;
import com.finflow.credit.loan.persistence.LoanInstallmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;

/** Daily overdue sweep; each loan is processed in its own transaction and re-runs are idempotent. */
@Component
public class LoanOverdueJob {

    private static final Logger log = LoggerFactory.getLogger(LoanOverdueJob.class);

    private final LoanInstallmentRepository installments;
    private final LoanOverdueService overdueService;
    private final Clock clock;

    public LoanOverdueJob(LoanInstallmentRepository installments, LoanOverdueService overdueService, Clock clock) {
        this.installments = installments;
        this.overdueService = overdueService;
        this.clock = clock;
    }

    @Scheduled(cron = "${finflow.lending.loan.overdue-cron:0 0 1 * * *}", zone = "${finflow.lending.zone:Asia/Kolkata}")
    public void scheduledRun() {
        OverdueRunResponse result = run(Times.today(clock));
        log.info("Loan overdue run asOf={} loans={} installments={} failures={}", result.asOf(),
                result.loansMarkedOverdue(), result.installmentsMarkedOverdue(), result.failures());
    }

    public OverdueRunResponse run(LocalDate asOf) {
        int loans = 0;
        int marked = 0;
        int failures = 0;
        for (Long loanId : installments.findLoanIdsWithDueBefore(
                EnumSet.of(LoanInstallment.Status.PENDING, LoanInstallment.Status.PARTIALLY_PAID), asOf)) {
            try {
                int count = overdueService.markOverdue(loanId, asOf);
                if (count > 0) {
                    loans++;
                    marked += count;
                }
            } catch (RuntimeException ex) {
                failures++;
                log.error("Overdue processing failed for loan {}", loanId, ex);
            }
        }
        return new OverdueRunResponse(asOf, loans, marked, failures);
    }
}
