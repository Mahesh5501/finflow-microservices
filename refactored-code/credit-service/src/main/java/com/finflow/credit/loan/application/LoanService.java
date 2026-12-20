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
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.loan.domain.EmiCalculator;
import com.finflow.credit.loan.domain.Loan;
import com.finflow.credit.loan.domain.LoanApplication;
import com.finflow.credit.loan.domain.LoanInstallment;
import com.finflow.credit.loan.dto.LoanDtos.InstallmentResponse;
import com.finflow.credit.loan.dto.LoanDtos.LoanApplicationRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanApplicationResponse;
import com.finflow.credit.loan.dto.LoanDtos.LoanDecisionRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanRejectRequest;
import com.finflow.credit.loan.dto.LoanDtos.LoanResponse;
import com.finflow.credit.loan.persistence.LoanApplicationRepository;
import com.finflow.credit.loan.persistence.LoanInstallmentRepository;
import com.finflow.credit.loan.persistence.LoanRepository;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.scoring.CreditScoreRecord;
import com.finflow.credit.scoring.CreditScoreRepository;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Loan origination: application (auto-rejected when ineligible, otherwise PENDING_REVIEW) → employee approval →
 * disbursement saga ({@code banking.credit-disbursement.requested}) → ACTIVE with amortisation schedule.
 */
@Service
public class LoanService implements BankReplyParticipant {

    private static final Logger log = LoggerFactory.getLogger(LoanService.class);

    private final LoanApplicationRepository applications;
    private final LoanRepository loans;
    private final LoanInstallmentRepository installments;
    private final CreditScoreRepository scores;
    private final LoanEligibilityService eligibility;
    private final BankingCommandService bankingCommands;
    private final OutboxService outbox;
    private final AuditService audit;
    private final CreditProperties properties;
    private final Clock clock;

    public LoanService(LoanApplicationRepository applications, LoanRepository loans,
                       LoanInstallmentRepository installments, CreditScoreRepository scores,
                       LoanEligibilityService eligibility, BankingCommandService bankingCommands, OutboxService outbox,
                       AuditService audit, CreditProperties properties, Clock clock) {
        this.applications = applications;
        this.loans = loans;
        this.installments = installments;
        this.scores = scores;
        this.eligibility = eligibility;
        this.bankingCommands = bankingCommands;
        this.outbox = outbox;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public LoanApplicationResponse apply(LoanApplicationRequest request, AuthenticatedUser user) {
        String currency = request.currency() == null ? properties.currency() : request.currency();
        if (!properties.currency().equals(currency)) {
            throw ApiException.unprocessable("CURRENCY_NOT_SUPPORTED", "Only " + properties.currency() + " loans are offered");
        }
        if (applications.existsByCustomerUserIdAndStatus(user.userId(), LoanApplication.Status.PENDING_REVIEW)) {
            throw ApiException.conflict("LOAN_APPLICATION_PENDING", "A loan application is already awaiting review");
        }
        LoanEligibilityService.Assessment assessment = eligibility.assess(user, request.principal(),
                request.tenureMonths(), request.monthlyIncome(), request.existingMonthlyEmi(),
                request.employmentType(), request.dateOfBirth());
        Instant now = Times.now(clock);
        CreditScoreRecord score = scores.save(new CreditScoreRecord(user.userId(),
                CreditScoreRecord.Purpose.LOAN_APPLICATION, assessment.input(), assessment.score(), now));
        LoanApplication.Status status = assessment.eligible()
                ? LoanApplication.Status.PENDING_REVIEW : LoanApplication.Status.REJECTED;
        String reason = assessment.eligible() ? "ELIGIBLE_PENDING_REVIEW" : String.join(",", assessment.reasons());
        LoanApplication application = applications.save(new LoanApplication(user.userId(),
                Money.of(request.principal()), request.tenureMonths(), request.purpose(),
                Money.of(request.monthlyIncome()), assessment.input().monthlyObligations(), request.employmentType(),
                assessment.input().age(), request.disbursementAccountId(), currency, score.getId(),
                assessment.score().score(), assessment.foirAfterLoan(), assessment.annualRate(),
                Money.of(assessment.emi()), status, reason, now));

        Map<String, Object> payload = applicationPayload(application);
        outbox.creditEvent("credit.loan.applied", "LOAN_APPLICATION", application.getId(), user.userId(), payload);
        if (status == LoanApplication.Status.REJECTED) {
            outbox.creditEvent("credit.loan.rejected", "LOAN_APPLICATION", application.getId(), user.userId(),
                    applicationPayload(application));
        }
        audit.record(user.actor(), "LOAN_APPLICATION_SUBMITTED", "LOAN_APPLICATION", application.getId(),
                AuditService.SUCCESS, "status=" + status + ",score=" + assessment.score().score() + ",reason=" + reason);
        return LoanApplicationResponse.from(application, Masking.account(application.getDisbursementAccountId()));
    }

    @Transactional
    public LoanApplicationResponse approve(Long applicationId, LoanDecisionRequest request, AuthenticatedUser employee) {
        LoanApplication application = applications.findByIdForUpdate(applicationId)
                .orElseThrow(() -> ApiException.notFound("Loan application"));
        requireReviewable(application);
        Instant now = Times.now(clock);
        BigDecimal emi = EmiCalculator.emi(application.getPrincipal(), application.getOfferedRate(),
                application.getTenureMonths());
        Loan loan = loans.save(new Loan(application.getId(), application.getCustomerUserId(),
                application.getPrincipal(), application.getOfferedRate(), application.getTenureMonths(), emi,
                application.getCurrency(), application.getDisbursementAccountId(), now));
        application.approve(loan.getId(), employee.userId(), now);
        BankRequest bankRequest = bankingCommands.requestDisbursement(loan.getId(), loan.getDisbursementAccountId(),
                loan.getCustomerUserId(), loan.getPrincipal(), loan.getCurrency());
        loan.attachBankRequest(bankRequest.getRequestId(), now);

        Map<String, Object> payload = applicationPayload(application);
        payload.put("loanId", loan.getId());
        outbox.creditEvent("credit.loan.approved", "LOAN", loan.getId(), loan.getCustomerUserId(), payload);
        audit.record(employee.actor(), "LOAN_APPLICATION_APPROVED", "LOAN_APPLICATION", application.getId(),
                AuditService.SUCCESS, request == null || request.note() == null ? null : "note=" + request.note());
        return LoanApplicationResponse.from(application, Masking.account(application.getDisbursementAccountId()));
    }

    @Transactional
    public LoanApplicationResponse reject(Long applicationId, LoanRejectRequest request, AuthenticatedUser employee) {
        LoanApplication application = applications.findByIdForUpdate(applicationId)
                .orElseThrow(() -> ApiException.notFound("Loan application"));
        requireReviewable(application);
        application.reject(request.reason(), employee.userId(), Times.now(clock));
        outbox.creditEvent("credit.loan.rejected", "LOAN_APPLICATION", application.getId(),
                application.getCustomerUserId(), applicationPayload(application));
        audit.record(employee.actor(), "LOAN_APPLICATION_REJECTED", "LOAN_APPLICATION", application.getId(),
                AuditService.SUCCESS, null);
        return LoanApplicationResponse.from(application, Masking.account(application.getDisbursementAccountId()));
    }

    @Override
    public BankRequest.ReferenceType referenceType() {
        return BankRequest.ReferenceType.LOAN_DISBURSEMENT;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onBankReply(BankRequest request, boolean success, String failureReason) {
        Optional<Loan> found = loans.findByIdForUpdate(request.getReferenceId());
        if (found.isEmpty()) {
            log.warn("Disbursement reply for unknown loan {}", request.getReferenceId());
            return;
        }
        Loan loan = found.get();
        if (loan.getStatus() != Loan.Status.DISBURSEMENT_PENDING) {
            return;
        }
        Instant now = Times.now(clock);
        Map<String, Object> payload = loanPayload(loan);
        if (!success) {
            loan.disbursementFailed(failureReason == null ? "DISBURSEMENT_FAILED" : failureReason, now);
            payload.put("reason", loan.getFailureReason());
            outbox.creditEvent("credit.loan.disbursement-failed", "LOAN", loan.getId(), loan.getCustomerUserId(),
                    payload);
            audit.record(AuditService.SYSTEM, "LOAN_DISBURSEMENT_FAILED", "LOAN", loan.getId(), AuditService.FAILURE,
                    loan.getFailureReason());
            return;
        }
        LocalDate disbursedOn = Times.today(clock);
        List<EmiCalculator.PlannedInstallment> plan = EmiCalculator.amortize(loan.getPrincipal(),
                loan.getAnnualRate(), loan.getTenureMonths());
        for (EmiCalculator.PlannedInstallment row : plan) {
            installments.save(new LoanInstallment(loan.getId(), row, disbursedOn.plusMonths(row.number()), now));
        }
        loan.disbursed(disbursedOn, disbursedOn.plusMonths(1), now);
        payload = loanPayload(loan);
        payload.put("disbursedOn", disbursedOn.toString());
        payload.put("firstDueDate", loan.getFirstDueDate().toString());
        outbox.creditEvent("credit.loan.disbursed", "LOAN", loan.getId(), loan.getCustomerUserId(), payload);
        audit.record(AuditService.SYSTEM, "LOAN_DISBURSED", "LOAN", loan.getId(), AuditService.SUCCESS,
                "principal=" + loan.getPrincipal().toPlainString());
    }

    @Transactional(readOnly = true)
    public LoanApplicationResponse getApplication(Long applicationId, AuthenticatedUser user) {
        LoanApplication application = applications.findById(applicationId)
                .orElseThrow(() -> ApiException.notFound("Loan application"));
        Permissions.requireOwnerOrManager(user, application.getCustomerUserId(), Permissions.LOANS_MANAGE,
                "Loan application");
        return LoanApplicationResponse.from(application, Masking.account(application.getDisbursementAccountId()));
    }

    @Transactional(readOnly = true)
    public CursorPage<LoanApplicationResponse> listApplications(AuthenticatedUser user, LoanApplication.Status status,
                                                                Integer limit, String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.LOANS_MANAGE) ? null : user.userId();
        List<LoanApplication> rows = applications.page(owner, status, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, a -> LoanApplicationResponse.from(a, Masking.account(a.getDisbursementAccountId())),
                LoanApplication::getCreatedAt, LoanApplication::getId);
    }

    @Transactional(readOnly = true)
    public LoanResponse getLoan(Long loanId, AuthenticatedUser user) {
        Loan loan = loans.findById(loanId).orElseThrow(() -> ApiException.notFound("Loan"));
        Permissions.requireOwnerOrManager(user, loan.getCustomerUserId(), Permissions.LOANS_MANAGE, "Loan");
        return toResponse(loan, installments.findByLoanIdOrderByInstallmentNumberAsc(loanId));
    }

    @Transactional(readOnly = true)
    public CursorPage<LoanResponse> listLoans(AuthenticatedUser user, Loan.Status status, Integer limit, String cursor) {
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        Long owner = user.has(Permissions.LOANS_MANAGE) ? null : user.userId();
        List<Loan> rows = loans.page(owner, status, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size,
                l -> toResponse(l, installments.findByLoanIdOrderByInstallmentNumberAsc(l.getId())),
                Loan::getCreatedAt, Loan::getId);
    }

    @Transactional(readOnly = true)
    public List<InstallmentResponse> schedule(Long loanId, AuthenticatedUser user) {
        Loan loan = loans.findById(loanId).orElseThrow(() -> ApiException.notFound("Loan"));
        Permissions.requireOwnerOrManager(user, loan.getCustomerUserId(), Permissions.LOANS_MANAGE, "Loan");
        return installments.findByLoanIdOrderByInstallmentNumberAsc(loanId).stream()
                .map(InstallmentResponse::from).toList();
    }

    static LoanResponse toResponse(Loan loan, List<LoanInstallment> schedule) {
        LocalDate nextDue = null;
        BigDecimal due = Money.ZERO;
        for (LoanInstallment installment : schedule) {
            if (!installment.isOpen()) {
                continue;
            }
            if (nextDue == null) {
                nextDue = installment.getDueDate();
            }
            if (installment.getStatus() == LoanInstallment.Status.OVERDUE
                    || installment.getStatus() == LoanInstallment.Status.PARTIALLY_PAID
                    || installment.getDueDate().equals(nextDue)) {
                due = due.add(installment.amountDue());
            }
        }
        return LoanResponse.from(loan, Masking.account(loan.getDisbursementAccountId()), nextDue, Money.of(due));
    }

    private static void requireReviewable(LoanApplication application) {
        if (application.getStatus() != LoanApplication.Status.PENDING_REVIEW) {
            throw ApiException.conflict("APPLICATION_NOT_REVIEWABLE",
                    "Only PENDING_REVIEW applications can be decided (status=" + application.getStatus() + ")");
        }
    }

    private static Map<String, Object> applicationPayload(LoanApplication application) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("applicationId", application.getId());
        payload.put("status", application.getStatus().name());
        payload.put("principal", application.getPrincipal());
        payload.put("tenureMonths", application.getTenureMonths());
        payload.put("annualRate", application.getOfferedRate());
        payload.put("emi", application.getEmi());
        payload.put("currency", application.getCurrency());
        payload.put("score", application.getScore());
        payload.put("reason", application.getDecisionReason());
        return payload;
    }

    static Map<String, Object> loanPayload(Loan loan) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("loanId", loan.getId());
        payload.put("applicationId", loan.getApplicationId());
        payload.put("status", loan.getStatus().name());
        payload.put("principal", loan.getPrincipal());
        payload.put("annualRate", loan.getAnnualRate());
        payload.put("tenureMonths", loan.getTenureMonths());
        payload.put("emi", loan.getEmi());
        payload.put("outstandingPrincipal", loan.getOutstandingPrincipal());
        payload.put("currency", loan.getCurrency());
        payload.put("account", Masking.account(loan.getDisbursementAccountId()));
        return payload;
    }
}
