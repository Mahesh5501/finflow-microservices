package com.finflow.credit.loan.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.loan.domain.Loan;
import com.finflow.credit.loan.domain.LoanInstallment;
import com.finflow.credit.loan.persistence.LoanInstallmentRepository;
import com.finflow.credit.loan.persistence.LoanRepository;
import com.finflow.credit.messaging.OutboxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/** Marks installments past their due date OVERDUE, levies the one-time penalty and flags the loan. */
@Service
public class LoanOverdueService {

    private final LoanRepository loans;
    private final LoanInstallmentRepository installments;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public LoanOverdueService(LoanRepository loans, LoanInstallmentRepository installments, OutboxService outbox,
                              AuditService audit, CreditProperties properties, Clock clock) {
        this.loans = loans;
        this.installments = installments;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return number of installments newly marked overdue (0 when re-run for the same day). */
    @Transactional
    public int markOverdue(Long loanId, LocalDate asOf) {
        Loan loan = loans.findByIdForUpdate(loanId).orElse(null);
        if (loan == null || !loan.isRepayable()) {
            return 0;
        }
        Instant now = Times.now(clock);
        int marked = 0;
        for (LoanInstallment installment : installments.findByLoanIdOrderByInstallmentNumberAsc(loanId)) {
            if (!installment.isOpen() || installment.getStatus() == LoanInstallment.Status.OVERDUE
                    || !installment.getDueDate().isBefore(asOf)) {
                continue;
            }
            BigDecimal penalty = installment.markOverdue(properties.loan().overduePenaltyRate(), now);
            loan.markOverdue(now);
            marked++;
            Map<String, Object> payload = LoanService.loanPayload(loan);
            payload.put("installmentNumber", installment.getInstallmentNumber());
            payload.put("dueDate", installment.getDueDate().toString());
            payload.put("penalty", Money.of(penalty));
            payload.put("amountDue", installment.amountDue());
            outbox.creditEvent("credit.loan.overdue", "LOAN", loan.getId(), loan.getCustomerUserId(), payload);
            audit.record(AuditService.SYSTEM, "LOAN_INSTALLMENT_OVERDUE", "LOAN", loan.getId(), AuditService.SUCCESS,
                    "installment=" + installment.getInstallmentNumber() + ",penalty=" + penalty.toPlainString());
        }
        return marked;
    }
}
