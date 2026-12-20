package com.finflow.credit.loan.dto;

import com.finflow.credit.loan.domain.EmiCalculator;
import com.finflow.credit.loan.domain.Loan;
import com.finflow.credit.loan.domain.LoanApplication;
import com.finflow.credit.loan.domain.LoanInstallment;
import com.finflow.credit.loan.domain.LoanRepayment;
import com.finflow.credit.scoring.EmploymentType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class LoanDtos {

    private LoanDtos() {
    }

    public record EligibilityRequest(
            @NotNull @DecimalMin("1") @Digits(integer = 15, fraction = 2) BigDecimal principal,
            @NotNull @Min(1) @Max(360) Integer tenureMonths,
            @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 2) BigDecimal monthlyIncome,
            @DecimalMin("0") @Digits(integer = 15, fraction = 2) BigDecimal existingMonthlyEmi,
            @NotNull EmploymentType employmentType,
            @NotNull @Past LocalDate dateOfBirth
    ) {
    }

    public record EligibilityResponse(
            boolean eligible,
            List<String> reasons,
            int score,
            BigDecimal annualRate,
            BigDecimal emi,
            BigDecimal foirAfterLoan,
            BigDecimal maxEligiblePrincipal,
            int tenureMonths
    ) {
    }

    public record QuoteRequest(
            @NotNull @DecimalMin("1") @Digits(integer = 15, fraction = 2) BigDecimal principal,
            @NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 6) BigDecimal annualRate,
            @NotNull @Min(1) @Max(360) Integer tenureMonths,
            Boolean includeSchedule
    ) {
    }

    public record ScheduleRow(int installmentNumber, BigDecimal openingPrincipal, BigDecimal principal,
                              BigDecimal interest, BigDecimal emi, BigDecimal closingPrincipal) {
        public static ScheduleRow from(EmiCalculator.PlannedInstallment p) {
            return new ScheduleRow(p.number(), p.openingPrincipal(), p.principal(), p.interest(), p.amount(),
                    p.closingPrincipal());
        }
    }

    public record QuoteResponse(BigDecimal principal, BigDecimal annualRate, int tenureMonths, BigDecimal emi,
                                BigDecimal totalInterest, BigDecimal totalPayable, List<ScheduleRow> schedule) {
    }

    public record LoanApplicationRequest(
            @NotNull @DecimalMin("1") @Digits(integer = 15, fraction = 2) BigDecimal principal,
            @NotNull @Min(1) @Max(360) Integer tenureMonths,
            @NotBlank @Size(max = 64) String purpose,
            @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 2) BigDecimal monthlyIncome,
            @DecimalMin("0") @Digits(integer = 15, fraction = 2) BigDecimal existingMonthlyEmi,
            @NotNull EmploymentType employmentType,
            @NotNull @Past LocalDate dateOfBirth,
            @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9-]+$") String disbursementAccountId,
            @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    public record LoanApplicationResponse(
            Long id,
            LoanApplication.Status status,
            BigDecimal principal,
            int tenureMonths,
            String purpose,
            String disbursementAccount,
            String currency,
            int score,
            BigDecimal foir,
            BigDecimal offeredRate,
            BigDecimal emi,
            String decisionReason,
            Long loanId,
            Instant createdAt,
            Instant reviewedAt
    ) {
        public static LoanApplicationResponse from(LoanApplication a, String maskedAccount) {
            return new LoanApplicationResponse(a.getId(), a.getStatus(), a.getPrincipal(), a.getTenureMonths(),
                    a.getPurpose(), maskedAccount, a.getCurrency(), a.getScore(), a.getFoir(), a.getOfferedRate(),
                    a.getEmi(), a.getDecisionReason(), a.getLoanId(), a.getCreatedAt(), a.getReviewedAt());
        }
    }

    public record LoanDecisionRequest(@Size(max = 255) String note) {
    }

    public record LoanRejectRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record LoanResponse(
            Long id,
            Long applicationId,
            Loan.Status status,
            BigDecimal principal,
            BigDecimal annualRate,
            int tenureMonths,
            BigDecimal emi,
            BigDecimal outstandingPrincipal,
            String currency,
            String disbursementAccount,
            LocalDate disbursedOn,
            LocalDate firstDueDate,
            LocalDate nextDueDate,
            BigDecimal amountDue,
            LocalDate closedOn,
            String failureReason,
            Instant createdAt
    ) {
        public static LoanResponse from(Loan l, String maskedAccount, LocalDate nextDueDate, BigDecimal amountDue) {
            return new LoanResponse(l.getId(), l.getApplicationId(), l.getStatus(), l.getPrincipal(),
                    l.getAnnualRate(), l.getTenureMonths(), l.getEmi(), l.getOutstandingPrincipal(), l.getCurrency(),
                    maskedAccount, l.getDisbursedOn(), l.getFirstDueDate(), nextDueDate, amountDue, l.getClosedOn(),
                    l.getFailureReason(), l.getCreatedAt());
        }
    }

    public record InstallmentResponse(
            int installmentNumber,
            LocalDate dueDate,
            BigDecimal openingPrincipal,
            BigDecimal principal,
            BigDecimal interest,
            BigDecimal emi,
            BigDecimal penalty,
            BigDecimal amountDue,
            BigDecimal closingPrincipal,
            LoanInstallment.Status status,
            LocalDate paidOn
    ) {
        public static InstallmentResponse from(LoanInstallment i) {
            BigDecimal due = i.isOpen() ? i.amountDue() : BigDecimal.ZERO;
            return new InstallmentResponse(i.getInstallmentNumber(), i.getDueDate(), i.getOpeningPrincipal(),
                    i.getPrincipalComponent(), i.getInterestComponent(), i.getEmiAmount(), i.getPenalty(), due,
                    i.getClosingPrincipal(), i.getStatus(), i.getPaidOn());
        }
    }

    /** {@code amount} is optional for EMI (defaults to everything currently due) and required for PREPAYMENT. */
    public record RepaymentRequest(
            @NotNull LoanRepayment.Type type,
            @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount,
            @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9-]+$") String sourceAccountId
    ) {
    }

    public record RepaymentResponse(
            Long id,
            Long loanId,
            LoanRepayment.Type type,
            BigDecimal amount,
            String currency,
            String sourceAccount,
            LoanRepayment.Status status,
            BigDecimal principalApplied,
            BigDecimal interestApplied,
            BigDecimal penaltyApplied,
            String failureReason,
            Instant createdAt,
            Instant completedAt
    ) {
        public static RepaymentResponse from(LoanRepayment r, String maskedAccount) {
            return new RepaymentResponse(r.getId(), r.getLoanId(), r.getRepaymentType(), r.getAmount(),
                    r.getCurrency(), maskedAccount, r.getStatus(), r.getPrincipalApplied(), r.getInterestApplied(),
                    r.getPenaltyApplied(), r.getFailureReason(), r.getCreatedAt(), r.getCompletedAt());
        }
    }

    public record OverdueRunResponse(LocalDate asOf, int loansMarkedOverdue, int installmentsMarkedOverdue,
                                     int failures) {
    }
}
