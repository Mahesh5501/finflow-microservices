package com.finflow.credit.loan.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reducing-balance EMI maths with {@link MathContext#DECIMAL128}; customer amounts rounded to paise (HALF_EVEN).
 * <pre>
 *   r   = annualRate / 12
 *   EMI = P · r · (1+r)^n / ((1+r)^n − 1)        (r = 0 ⇒ EMI = P / n)
 * </pre>
 * The amortisation schedule charges {@code interest_i = round(balance × r)}, {@code principal_i = EMI − interest_i},
 * and the last installment absorbs rounding so Σ principal == P exactly.
 */
public final class EmiCalculator {

    public static final MathContext MC = MathContext.DECIMAL128;
    private static final int SCALE = 2;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    public record PlannedInstallment(int number, BigDecimal openingPrincipal, BigDecimal principal,
                                     BigDecimal interest, BigDecimal amount, BigDecimal closingPrincipal) {
    }

    private EmiCalculator() {
    }

    public static BigDecimal monthlyRate(BigDecimal annualRate) {
        return annualRate.divide(TWELVE, MC);
    }

    public static BigDecimal emi(BigDecimal principal, BigDecimal annualRate, int months) {
        validate(principal, annualRate, months);
        if (annualRate.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(months), SCALE, ROUNDING);
        }
        BigDecimal r = monthlyRate(annualRate);
        BigDecimal growth = BigDecimal.ONE.add(r, MC).pow(months, MC);
        BigDecimal numerator = principal.multiply(r, MC).multiply(growth, MC);
        BigDecimal denominator = growth.subtract(BigDecimal.ONE, MC);
        return numerator.divide(denominator, MC).setScale(SCALE, ROUNDING);
    }

    public static List<PlannedInstallment> amortize(BigDecimal principal, BigDecimal annualRate, int months) {
        BigDecimal emi = emi(principal, annualRate, months);
        BigDecimal r = monthlyRate(annualRate);
        BigDecimal balance = principal.setScale(SCALE, ROUNDING);
        List<PlannedInstallment> plan = new ArrayList<>(months);
        for (int i = 1; i <= months; i++) {
            BigDecimal interest = balance.multiply(r, MC).setScale(SCALE, ROUNDING);
            BigDecimal principalPart = i == months ? balance : emi.subtract(interest);
            if (principalPart.compareTo(balance) > 0) {
                principalPart = balance;
            }
            if (principalPart.signum() < 0) {
                principalPart = BigDecimal.ZERO.setScale(SCALE);
            }
            BigDecimal closing = balance.subtract(principalPart);
            plan.add(new PlannedInstallment(i, balance, principalPart, interest, principalPart.add(interest), closing));
            balance = closing;
        }
        return plan;
    }

    /** Largest principal serviceable by {@code emi}: P = EMI · ((1+r)^n − 1) / (r · (1+r)^n), rounded down. */
    public static BigDecimal principalForEmi(BigDecimal emi, BigDecimal annualRate, int months) {
        if (emi.signum() <= 0) {
            return BigDecimal.ZERO.setScale(SCALE);
        }
        if (annualRate.signum() == 0) {
            return emi.multiply(BigDecimal.valueOf(months)).setScale(SCALE, RoundingMode.DOWN);
        }
        BigDecimal r = monthlyRate(annualRate);
        BigDecimal growth = BigDecimal.ONE.add(r, MC).pow(months, MC);
        return emi.multiply(growth.subtract(BigDecimal.ONE, MC), MC)
                .divide(r.multiply(growth, MC), MC)
                .setScale(SCALE, RoundingMode.DOWN);
    }

    public static BigDecimal totalInterest(List<PlannedInstallment> plan) {
        return plan.stream().map(PlannedInstallment::interest).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void validate(BigDecimal principal, BigDecimal annualRate, int months) {
        Objects.requireNonNull(principal, "principal");
        Objects.requireNonNull(annualRate, "annualRate");
        if (principal.signum() <= 0) {
            throw new IllegalArgumentException("principal must be positive");
        }
        if (annualRate.signum() < 0) {
            throw new IllegalArgumentException("annualRate must not be negative");
        }
        if (months <= 0) {
            throw new IllegalArgumentException("months must be positive");
        }
    }
}
