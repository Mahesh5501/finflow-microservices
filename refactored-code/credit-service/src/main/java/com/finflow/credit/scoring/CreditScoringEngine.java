package com.finflow.credit.scoring;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.util.Objects;

/**
 * Simulated credit bureau. Deterministic, pure function of income / obligations / employment / age / KYC.
 *
 * <pre>
 * score = clamp(300 .. 900,
 *           300                                   base
 *         + income points   (annual)              >=24L:250  >=12L:200  >=6L:150  >=3L:100  >=1.5L:50  else 0
 *         + FOIR points     (obligations / monthly income)
 *                                                 <=20%:200  <=35%:150  <=50%:80  <=65%:20   else -50
 *         + employment      SALARIED 80, SELF_EMPLOYED 60, RETIRED 40, STUDENT 10, UNEMPLOYED 0
 *         + age             25..55: 50, 21..24 or 56..65: 25, else 0
 *         + KYC verified    50)
 * </pre>
 */
public final class CreditScoringEngine {

    public static final String MODEL_VERSION = "FINFLOW-SIM-1";
    public static final int MIN_SCORE = 300;
    public static final int MAX_SCORE = 900;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    /** FOIR reported when income is zero (cannot service any obligation). */
    private static final BigDecimal FOIR_CAP = new BigDecimal("9.999999");

    public record ScoringInput(BigDecimal annualIncome, BigDecimal monthlyObligations, EmploymentType employmentType,
                               int age, boolean kycVerified) {
        public ScoringInput {
            Objects.requireNonNull(annualIncome, "annualIncome");
            Objects.requireNonNull(monthlyObligations, "monthlyObligations");
            Objects.requireNonNull(employmentType, "employmentType");
        }
    }

    public record ScoreResult(int score, BigDecimal foir, String breakdown) {
    }

    private CreditScoringEngine() {
    }

    public static ScoreResult score(ScoringInput input) {
        BigDecimal foir = foir(input.monthlyObligations(), input.annualIncome().divide(TWELVE, MathContext.DECIMAL128));
        int income = incomePoints(input.annualIncome());
        int foirPts = foirPoints(foir);
        int employment = input.employmentType().scorePoints();
        int age = agePoints(input.age());
        int kyc = input.kycVerified() ? 50 : 0;
        int raw = 300 + income + foirPts + employment + age + kyc;
        int score = Math.max(MIN_SCORE, Math.min(MAX_SCORE, raw));
        String breakdown = "base=300,income=" + income + ",foir=" + foirPts + ",employment=" + employment
                + ",age=" + age + ",kyc=" + kyc;
        return new ScoreResult(score, foir, breakdown);
    }

    /** Fixed obligations to income ratio, scale 6. */
    public static BigDecimal foir(BigDecimal monthlyObligations, BigDecimal monthlyIncome) {
        if (monthlyIncome == null || monthlyIncome.signum() <= 0) {
            return monthlyObligations != null && monthlyObligations.signum() > 0 ? FOIR_CAP : BigDecimal.ZERO.setScale(6);
        }
        BigDecimal ratio = monthlyObligations.divide(monthlyIncome, MathContext.DECIMAL128).setScale(6, RoundingMode.HALF_EVEN);
        return ratio.compareTo(FOIR_CAP) > 0 ? FOIR_CAP : ratio;
    }

    public static int ageOn(LocalDate dateOfBirth, LocalDate today) {
        return Period.between(dateOfBirth, today).getYears();
    }

    static int incomePoints(BigDecimal annualIncome) {
        if (annualIncome.compareTo(new BigDecimal("2400000")) >= 0) {
            return 250;
        }
        if (annualIncome.compareTo(new BigDecimal("1200000")) >= 0) {
            return 200;
        }
        if (annualIncome.compareTo(new BigDecimal("600000")) >= 0) {
            return 150;
        }
        if (annualIncome.compareTo(new BigDecimal("300000")) >= 0) {
            return 100;
        }
        if (annualIncome.compareTo(new BigDecimal("150000")) >= 0) {
            return 50;
        }
        return 0;
    }

    static int foirPoints(BigDecimal foir) {
        if (foir.compareTo(new BigDecimal("0.20")) <= 0) {
            return 200;
        }
        if (foir.compareTo(new BigDecimal("0.35")) <= 0) {
            return 150;
        }
        if (foir.compareTo(new BigDecimal("0.50")) <= 0) {
            return 80;
        }
        if (foir.compareTo(new BigDecimal("0.65")) <= 0) {
            return 20;
        }
        return -50;
    }

    static int agePoints(int age) {
        if (age >= 25 && age <= 55) {
            return 50;
        }
        if ((age >= 21 && age <= 24) || (age >= 56 && age <= 65)) {
            return 25;
        }
        return 0;
    }
}
