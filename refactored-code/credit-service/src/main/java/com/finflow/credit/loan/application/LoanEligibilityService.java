package com.finflow.credit.loan.application;

import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.Money;
import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.customer.CustomerGate;
import com.finflow.credit.loan.domain.EmiCalculator;
import com.finflow.credit.loan.dto.LoanDtos.EligibilityRequest;
import com.finflow.credit.loan.dto.LoanDtos.EligibilityResponse;
import com.finflow.credit.loan.dto.LoanDtos.QuoteRequest;
import com.finflow.credit.loan.dto.LoanDtos.QuoteResponse;
import com.finflow.credit.loan.dto.LoanDtos.ScheduleRow;
import com.finflow.credit.scoring.CreditScoringEngine;
import com.finflow.credit.scoring.CreditScoringEngine.ScoreResult;
import com.finflow.credit.scoring.CreditScoringEngine.ScoringInput;
import com.finflow.credit.scoring.EmploymentType;
import com.finflow.credit.security.AuthenticatedUser;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Personal-loan underwriting: simulated bureau score ≥ min score (650) and post-loan FOIR
 * ({@code (existing EMIs + new EMI) / monthly income}) ≤ max FOIR (50%). Rate is priced off the score.
 */
@Service
public class LoanEligibilityService {

    public record Assessment(ScoringInput input, ScoreResult score, BigDecimal annualRate, BigDecimal emi,
                             BigDecimal foirAfterLoan, BigDecimal maxEligiblePrincipal, List<String> reasons) {
        public boolean eligible() {
            return reasons.isEmpty();
        }
    }

    private final CustomerGate customerGate;
    private final CreditProperties properties;
    private final Clock clock;

    public LoanEligibilityService(CustomerGate customerGate, CreditProperties properties, Clock clock) {
        this.customerGate = customerGate;
        this.properties = properties;
        this.clock = clock;
    }

    /** Annual rate by score band: ≥780 → 10.5%, ≥720 → 12%, otherwise 14%. */
    public static BigDecimal rateForScore(int score) {
        if (score >= 780) {
            return new BigDecimal("0.105000");
        }
        if (score >= 720) {
            return new BigDecimal("0.120000");
        }
        return new BigDecimal("0.140000");
    }

    public EligibilityResponse check(EligibilityRequest request, AuthenticatedUser user) {
        Assessment a = assess(user, request.principal(), request.tenureMonths(), request.monthlyIncome(),
                request.existingMonthlyEmi(), request.employmentType(), request.dateOfBirth());
        return new EligibilityResponse(a.eligible(), a.reasons(), a.score().score(), a.annualRate(), a.emi(),
                a.foirAfterLoan(), a.maxEligiblePrincipal(), request.tenureMonths());
    }

    public Assessment assess(AuthenticatedUser user, BigDecimal principal, int tenureMonths, BigDecimal monthlyIncome,
                             BigDecimal existingMonthlyEmi, EmploymentType employmentType, LocalDate dateOfBirth) {
        CreditProperties.Loan rules = properties.loan();
        BigDecimal amount = Money.positive(principal, "principal");
        if (amount.compareTo(rules.minPrincipal()) < 0 || amount.compareTo(rules.maxPrincipal()) > 0) {
            throw ApiException.unprocessable("PRINCIPAL_OUT_OF_RANGE", "principal must be between "
                    + rules.minPrincipal().toPlainString() + " and " + rules.maxPrincipal().toPlainString());
        }
        if (tenureMonths < rules.minTenureMonths() || tenureMonths > rules.maxTenureMonths()) {
            throw ApiException.unprocessable("TENURE_OUT_OF_RANGE", "tenureMonths must be between "
                    + rules.minTenureMonths() + " and " + rules.maxTenureMonths());
        }
        CustomerGate.CustomerSnapshot customer = customerGate.requireEligible(user);
        BigDecimal income = Money.nonNegative(monthlyIncome, "monthlyIncome");
        BigDecimal existing = Money.nonNegative(existingMonthlyEmi, "existingMonthlyEmi");
        int age = CreditScoringEngine.ageOn(dateOfBirth, Times.today(clock));
        ScoringInput input = new ScoringInput(Money.of(income.multiply(BigDecimal.valueOf(12))), existing,
                employmentType, age, customer.kycVerified());
        ScoreResult score = CreditScoringEngine.score(input);
        BigDecimal rate = rateForScore(score.score());
        BigDecimal emi = EmiCalculator.emi(amount, rate, tenureMonths);
        BigDecimal foirAfter = CreditScoringEngine.foir(existing.add(emi), income);
        BigDecimal headroom = income.multiply(rules.maxFoir()).subtract(existing);
        BigDecimal maxPrincipal = Money.min(EmiCalculator.principalForEmi(headroom, rate, tenureMonths),
                rules.maxPrincipal()).setScale(Money.CURRENCY_SCALE, RoundingMode.DOWN);

        List<String> reasons = new ArrayList<>();
        if (!customer.kycVerified()) {
            reasons.add("KYC_NOT_VERIFIED");
        }
        if (age < 21 || age > 65) {
            reasons.add("AGE_OUT_OF_RANGE");
        }
        if (score.score() < rules.minScore()) {
            reasons.add("SCORE_BELOW_MINIMUM");
        }
        if (foirAfter.compareTo(rules.maxFoir()) > 0) {
            reasons.add("FOIR_ABOVE_LIMIT");
        }
        return new Assessment(input, score, rate, emi, foirAfter, maxPrincipal.max(BigDecimal.ZERO), List.copyOf(reasons));
    }

    public QuoteResponse quote(QuoteRequest request) {
        BigDecimal principal = Money.positive(request.principal(), "principal");
        BigDecimal rate = request.annualRate().setScale(6, RoundingMode.HALF_EVEN);
        List<EmiCalculator.PlannedInstallment> plan = EmiCalculator.amortize(principal, rate, request.tenureMonths());
        BigDecimal emi = EmiCalculator.emi(principal, rate, request.tenureMonths());
        BigDecimal totalInterest = EmiCalculator.totalInterest(plan);
        BigDecimal scaledPrincipal = principal.setScale(Money.CURRENCY_SCALE, RoundingMode.HALF_EVEN);
        List<ScheduleRow> rows = Boolean.TRUE.equals(request.includeSchedule())
                ? plan.stream().map(ScheduleRow::from).toList() : List.of();
        return new QuoteResponse(scaledPrincipal, rate, request.tenureMonths(), emi, totalInterest,
                scaledPrincipal.add(totalInterest, MathContext.DECIMAL128), rows);
    }
}
