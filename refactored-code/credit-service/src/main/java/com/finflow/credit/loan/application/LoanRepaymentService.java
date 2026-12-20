package com.finflow.credit.loan.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.banking.BankReplyParticipant;
import com.finflow.credit.banking.BankRequest;
import com.finflow.credit.banking.BankingCommandService;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.common.Masking;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.loan.domain.EmiCalculator;
import com.finflow.credit.loan.domain.Loan;
import com.finflow.credit.loan.domain.LoanInstallment;
import com.finflow.credit.loan.domain.LoanRepayment;
import com.finflow.credit.loan.dto.LoanDtos.RepaymentRequest;
import com.finflow.credit.loan.dto.LoanDtos.RepaymentResponse;
import com.finflow.credit.loan.persistence.LoanInstallmentRepository;
import com.finflow.credit.loan.persistence.LoanRepaymentRepository;
import com.finflow.credit.loan.persistence.LoanRepository;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Loan repayment saga ({@code banking.credit-debit.requested}, referenceType LOAN_REPAYMENT).
 * <ul>
 *   <li>EMI: allocated oldest-installment-first, each installment penalty → interest → principal.</li>
 *   <li>PREPAYMENT: clears overdue / partially paid installments first, the remainder reduces principal and the
 *       untouched installments are re-amortised over the same remaining tenure (lower EMI); paying the full
 *       outstanding principal closes the loan.</li>
 * </ul>
 * One repayment may be in flight per loan so the payable amount computed at initiation stays valid.
 */
@Service
public class LoanRepaymentService implements BankReplyParticipant {

    private static final Logger log = LoggerFactory.getLogger(LoanRepaymentService.class);

    private final LoanRepository loans;
    private final LoanInstallmentRepository installments;
    private final LoanRepaymentRepository repayments;
    private final BankingCommandService bankingCommands;
    private final OutboxService outbox;
    private final AuditService audit;
    private final Clock clock;

    public LoanRepaymentService(LoanRepository loans, LoanInstallmentRepository installments,
                                LoanRepaymentRepository repayments, BankingCommandService bankingCommands,
                                OutboxService outbox, AuditService audit, Clock clock) {
        this.loans = loans;
        this.installments = installments;
        this.repayments = repayments;
        this.bankingCommands = bankingCommands;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public RepaymentResponse initiate(Long loanId, RepaymentRequest request, AuthenticatedUser user) {
        Loan loan = loans.findByIdForUpdate(loanId).orElseThrow(() -> ApiException.notFound("Loan"));
        Permissions.requireOwner(user, loan.getCustomerUserId(), "Loan");
        if (!loan.isRepayable()) {
            throw ApiException.unprocessable("LOAN_NOT_REPAYABLE", "Loan is " + loan.getStatus());
        }
        if (repayments.existsByLoanIdAndStatus(loanId, LoanRepayment.Status.PENDING)) {
            throw ApiException.conflict("REPAYMENT_IN_PROGRESS", "Another repayment for this loan is still pending");
        }
        List<LoanInstallment> schedule = installments.findByLoanIdOrderByInstallmentNumberAsc(loanId);
        LocalDate today = Times.today(clock);
        BigDecimal amount;
        if (request.type() == LoanRepayment.Type.EMI) {
            BigDecimal totalPayable = schedule.stream().filter(LoanInstallment::isOpen)
                    .map(LoanInstallment::amountDue).reduce(Money.ZERO, BigDecimal::add);
            amount = request.amount() == null ? currentlyDue(schedule, today) : Money.positive(request.amount(), "amount");
            if (amount.compareTo(totalPayable) > 0) {
                throw ApiException.unprocessable("REPAYMENT_EXCEEDS_DUES",
                        "EMI repayment exceeds the total of open installments; use PREPAYMENT");
            }
        } else {
            if (request.amount() == null) {
                throw ApiException.badRequest("AMOUNT_REQUIRED", "amount is required for PREPAYMENT");
            }
            amount = Money.positive(request.amount(), "amount");
            BigDecimal arrears = schedule.stream().filter(i -> isTouched(i))
                    .map(i -> i.amountDue().subtract(unpaidPrincipal(i))).reduce(Money.ZERO, BigDecimal::add);
            BigDecimal maximum = Money.of(loan.getOutstandingPrincipal().add(arrears));
            if (amount.compareTo(maximum) > 0) {
                throw ApiException.unprocessable("PREPAYMENT_EXCEEDS_OUTSTANDING",
                        "Prepayment exceeds the outstanding principal plus arrears (" + maximum.toPlainString() + ")");
            }
        }
        if (amount.signum() <= 0) {
            throw ApiException.unprocessable("NOTHING_DUE", "There is nothing due on this loan");
        }
        Instant now = Times.now(clock);
        LoanRepayment repayment = repayments.save(new LoanRepayment(loanId, loan.getCustomerUserId(), request.type(),
                amount, loan.getCurrency(), request.sourceAccountId(), now));
        BankRequest bankRequest = bankingCommands.requestDebit(BankRequest.ReferenceType.LOAN_REPAYMENT,
                repayment.getId(), request.sourceAccountId(), loan.getCustomerUserId(), amount, loan.getCurrency());
        repayment.attachBankRequest(bankRequest.getRequestId(), now);
        audit.record(user.actor(), "LOAN_REPAYMENT_INITIATED", "LOAN", loanId, AuditService.SUCCESS,
                "type=" + request.type() + ",amount=" + amount.toPlainString());
        return RepaymentResponse.from(repayment, Masking.account(repayment.getSourceAccountId()));
    }

    @Override
    public BankRequest.ReferenceType referenceType() {
        return BankRequest.ReferenceType.LOAN_REPAYMENT;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBankReply(BankRequest request, boolean success, String failureReason) {
        LoanRepayment snapshot = repayments.findById(request.getReferenceId()).orElse(null);
        if (snapshot == null) {
            log.warn("Bank reply for unknown loan repayment {}", request.getReferenceId());
            return;
        }
        Loan loan = loans.findByIdForUpdate(snapshot.getLoanId())
                .orElseThrow(() -> new IllegalStateException("Loan missing for repayment " + snapshot.getId()));
        LoanRepayment repayment = repayments.findByIdForUpdate(snapshot.getId()).orElseThrow();
        if (repayment.getStatus() != LoanRepayment.Status.PENDING) {
            return;
        }
        Instant now = Times.now(clock);
        if (!success) {
            repayment.fail(failureReason == null ? "DEBIT_FAILED" : failureReason, now);
            Map<String, Object> payload = LoanService.loanPayload(loan);
            payload.put("repaymentId", repayment.getId());
            payload.put("amount", repayment.getAmount());
            payload.put("reason", repayment.getFailureReason());
            outbox.creditEvent("credit.loan.repayment-failed", "LOAN", loan.getId(), loan.getCustomerUserId(), payload);
            audit.record(AuditService.SYSTEM, "LOAN_REPAYMENT_FAILED", "LOAN", loan.getId(), AuditService.FAILURE,
                    repayment.getFailureReason());
            return;
        }
        LocalDate today = Times.today(clock);
        List<LoanInstallment> schedule = installments.findByLoanIdOrderByInstallmentNumberAsc(loan.getId());
        Totals totals = repayment.getRepaymentType() == LoanRepayment.Type.EMI
                ? applyEmi(schedule, repayment.getAmount(), today, now)
                : applyPrepayment(loan, schedule, repayment.getAmount(), today, now);
        loan.reducePrincipal(totals.principal, now);
        repayment.complete(totals.principal, totals.interest, totals.penalty, now);

        boolean anyOpen = schedule.stream().anyMatch(LoanInstallment::isOpen);
        if (!anyOpen || loan.getOutstandingPrincipal().signum() == 0) {
            schedule.stream().filter(LoanInstallment::isOpen).forEach(i -> i.cancel(now));
            loan.close(today, now);
        } else if (schedule.stream().noneMatch(i -> i.getStatus() == LoanInstallment.Status.OVERDUE)) {
            loan.markCurrent(now);
        }
        Map<String, Object> payload = LoanService.loanPayload(loan);
        payload.put("repaymentId", repayment.getId());
        payload.put("repaymentType", repayment.getRepaymentType().name());
        payload.put("amount", repayment.getAmount());
        payload.put("principalApplied", repayment.getPrincipalApplied());
        payload.put("interestApplied", repayment.getInterestApplied());
        payload.put("penaltyApplied", repayment.getPenaltyApplied());
        outbox.creditEvent("credit.loan.emi-paid", "LOAN", loan.getId(), loan.getCustomerUserId(), payload);
        if (loan.getStatus() == Loan.Status.CLOSED) {
            outbox.creditEvent("credit.loan.closed", "LOAN", loan.getId(), loan.getCustomerUserId(),
                    LoanService.loanPayload(loan));
        }
        audit.record(AuditService.SYSTEM, "LOAN_REPAYMENT_APPLIED", "LOAN", loan.getId(), AuditService.SUCCESS,
                "repaymentId=" + repayment.getId() + ",principal=" + totals.principal.toPlainString());
    }

    @Transactional(readOnly = true)
    public CursorPage<RepaymentResponse> list(Long loanId, AuthenticatedUser user, Integer limit, String cursor) {
        Loan loan = loans.findById(loanId).orElseThrow(() -> ApiException.notFound("Loan"));
        Permissions.requireOwnerOrManager(user, loan.getCustomerUserId(), Permissions.LOANS_MANAGE, "Loan");
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        List<LoanRepayment> rows = repayments.page(loanId, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, r -> RepaymentResponse.from(r, Masking.account(r.getSourceAccountId())),
                LoanRepayment::getCreatedAt, LoanRepayment::getId);
    }

    /** Arrears plus the installment(s) due today or earlier; if nothing is due yet, the next installment. */
    static BigDecimal currentlyDue(List<LoanInstallment> schedule, LocalDate today) {
        BigDecimal due = Money.ZERO;
        LoanInstallment next = null;
        for (LoanInstallment installment : schedule) {
            if (!installment.isOpen()) {
                continue;
            }
            if (next == null) {
                next = installment;
            }
            if (!installment.getDueDate().isAfter(today) || isTouched(installment)) {
                due = due.add(installment.amountDue());
            }
        }
        if (due.signum() == 0 && next != null) {
            due = next.amountDue();
        }
        return Money.of(due);
    }

    private Totals applyEmi(List<LoanInstallment> schedule, BigDecimal amount, LocalDate today, Instant now) {
        Totals totals = new Totals();
        BigDecimal remaining = amount;
        for (LoanInstallment installment : schedule) {
            if (remaining.signum() <= 0) {
                break;
            }
            LoanInstallment.Allocation allocation = installment.pay(remaining, today, now);
            totals.add(allocation);
            remaining = remaining.subtract(allocation.total());
        }
        return totals;
    }

    private Totals applyPrepayment(Loan loan, List<LoanInstallment> schedule, BigDecimal amount, LocalDate today,
                                   Instant now) {
        Totals totals = new Totals();
        BigDecimal remaining = amount;
        for (LoanInstallment installment : schedule) {
            if (remaining.signum() <= 0) {
                break;
            }
            if (isTouched(installment)) {
                LoanInstallment.Allocation allocation = installment.pay(remaining, today, now);
                totals.add(allocation);
                remaining = remaining.subtract(allocation.total());
            }
        }
        boolean arrearsCleared = schedule.stream().noneMatch(LoanInstallment::isOpen)
                || schedule.stream().filter(LoanInstallment::isOpen).noneMatch(LoanRepaymentService::isTouched);
        if (remaining.signum() <= 0 || !arrearsCleared) {
            return totals;
        }
        BigDecimal principalBase = Money.of(loan.getOutstandingPrincipal().subtract(totals.principal));
        BigDecimal toPrincipal = Money.min(remaining, principalBase);
        totals.principal = totals.principal.add(toPrincipal);
        BigDecimal newBase = Money.of(principalBase.subtract(toPrincipal));
        List<LoanInstallment> untouched = schedule.stream()
                .filter(i -> i.getStatus() == LoanInstallment.Status.PENDING && i.paidTotal().signum() == 0)
                .toList();
        if (newBase.signum() == 0 || untouched.isEmpty()) {
            return totals;
        }
        List<EmiCalculator.PlannedInstallment> plan = EmiCalculator.amortize(newBase, loan.getAnnualRate(),
                untouched.size());
        for (int i = 0; i < untouched.size(); i++) {
            EmiCalculator.PlannedInstallment row = plan.get(i);
            untouched.get(i).replan(new EmiCalculator.PlannedInstallment(untouched.get(i).getInstallmentNumber(),
                    row.openingPrincipal(), row.principal(), row.interest(), row.amount(), row.closingPrincipal()), now);
        }
        loan.reschedule(EmiCalculator.emi(newBase, loan.getAnnualRate(), untouched.size()), now);
        return totals;
    }

    /** Installments that already carry arrears: overdue or partially paid. */
    private static boolean isTouched(LoanInstallment installment) {
        return installment.getStatus() == LoanInstallment.Status.OVERDUE
                || installment.getStatus() == LoanInstallment.Status.PARTIALLY_PAID;
    }

    private static BigDecimal unpaidPrincipal(LoanInstallment installment) {
        return installment.getPrincipalComponent().subtract(installment.getPrincipalPaid());
    }

    private static final class Totals {
        private BigDecimal principal = Money.ZERO;
        private BigDecimal interest = Money.ZERO;
        private BigDecimal penalty = Money.ZERO;

        private void add(LoanInstallment.Allocation allocation) {
            principal = principal.add(allocation.principal());
            interest = interest.add(allocation.interest());
            penalty = penalty.add(allocation.penalty());
        }
    }
}
