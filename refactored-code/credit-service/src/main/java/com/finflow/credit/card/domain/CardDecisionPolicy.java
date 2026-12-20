package com.finflow.credit.card.domain;

import com.finflow.credit.common.Money;
import com.finflow.credit.scoring.CreditScoringEngine.ScoreResult;
import com.finflow.credit.scoring.CreditScoringEngine.ScoringInput;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Pure card underwriting rules (evaluated in order):
 * <ol>
 *   <li>age &lt; 21 or &gt; 70 → REJECTED (AGE_OUT_OF_RANGE)</li>
 *   <li>FOIR &gt; 65% → REJECTED (FOIR_ABOVE_65_PERCENT)</li>
 *   <li>score &lt; 600 → REJECTED (SCORE_BELOW_600)</li>
 *   <li>score 600..649 → MANUAL_REVIEW (SCORE_600_649)</li>
 *   <li>tier by score (≥750 PLATINUM, ≥700 GOLD, else CLASSIC);
 *       limit = min(requested, monthlyIncome × tier multiple, tier cap) floored to ₹1,000</li>
 *   <li>limit &lt; ₹10,000 → MANUAL_REVIEW (LIMIT_BELOW_MINIMUM)</li>
 *   <li>KYC not verified → MANUAL_REVIEW (KYC_NOT_VERIFIED)</li>
 *   <li>otherwise APPROVED</li>
 * </ol>
 */
public final class CardDecisionPolicy {

    public static final BigDecimal MIN_LIMIT = new BigDecimal("10000");
    private static final BigDecimal FOIR_REJECT = new BigDecimal("0.65");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");

    public record CardDecision(CardApplicationStatus status, ProductTier tier, BigDecimal limit, BigDecimal apr,
                               String reason) {
    }

    private CardDecisionPolicy() {
    }

    public static CardDecision decide(ScoringInput input, ScoreResult score, BigDecimal requestedLimit) {
        if (input.age() < 21 || input.age() > 70) {
            return new CardDecision(CardApplicationStatus.REJECTED, null, null, null, "AGE_OUT_OF_RANGE");
        }
        if (score.foir().compareTo(FOIR_REJECT) > 0) {
            return new CardDecision(CardApplicationStatus.REJECTED, null, null, null, "FOIR_ABOVE_65_PERCENT");
        }
        if (score.score() < 600) {
            return new CardDecision(CardApplicationStatus.REJECTED, null, null, null, "SCORE_BELOW_600");
        }
        ProductTier tier = ProductTier.forScore(score.score());
        BigDecimal limit = proposedLimit(tier, input.annualIncome(), requestedLimit);
        if (score.score() < 650) {
            return new CardDecision(CardApplicationStatus.MANUAL_REVIEW, tier, limit, tier.apr(), "SCORE_600_649");
        }
        if (limit.compareTo(MIN_LIMIT) < 0) {
            return new CardDecision(CardApplicationStatus.MANUAL_REVIEW, tier, limit, tier.apr(), "LIMIT_BELOW_MINIMUM");
        }
        if (!input.kycVerified()) {
            return new CardDecision(CardApplicationStatus.MANUAL_REVIEW, tier, limit, tier.apr(), "KYC_NOT_VERIFIED");
        }
        return new CardDecision(CardApplicationStatus.APPROVED, tier, limit, tier.apr(), "AUTO_APPROVED");
    }

    public static BigDecimal proposedLimit(ProductTier tier, BigDecimal annualIncome, BigDecimal requestedLimit) {
        BigDecimal monthlyIncome = annualIncome.divide(BigDecimal.valueOf(12), MathContext.DECIMAL128);
        BigDecimal byIncome = monthlyIncome.multiply(BigDecimal.valueOf(tier.incomeMultiple()));
        BigDecimal limit = Money.min(Money.min(requestedLimit, byIncome), tier.limitCap());
        BigDecimal floored = limit.divide(THOUSAND, 0, RoundingMode.FLOOR).multiply(THOUSAND);
        return Money.of(floored.max(BigDecimal.ZERO));
    }
}
