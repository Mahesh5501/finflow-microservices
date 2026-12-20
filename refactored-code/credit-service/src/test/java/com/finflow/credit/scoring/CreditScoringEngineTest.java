package com.finflow.credit.scoring;

import com.finflow.credit.card.domain.CardApplicationStatus;
import com.finflow.credit.card.domain.CardDecisionPolicy;
import com.finflow.credit.card.domain.ProductTier;
import com.finflow.credit.scoring.CreditScoringEngine.ScoreResult;
import com.finflow.credit.scoring.CreditScoringEngine.ScoringInput;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class CreditScoringEngineTest {

    @Test
    void strongApplicantScoresHighAndIsAutoApprovedPlatinum() {
        ScoringInput input = new ScoringInput(new BigDecimal("1200000"), new BigDecimal("10000"),
                EmploymentType.SALARIED, 30, true);

        ScoreResult result = CreditScoringEngine.score(input);
        CardDecisionPolicy.CardDecision decision =
                CardDecisionPolicy.decide(input, result, new BigDecimal("300000"));

        // 300 + income 200 + FOIR(10%) 200 + salaried 80 + age 50 + KYC 50
        assertThat(result.score()).isEqualTo(880);
        assertThat(result.foir()).isEqualByComparingTo("0.100000");
        assertThat(decision.status()).isEqualTo(CardApplicationStatus.APPROVED);
        assertThat(decision.tier()).isEqualTo(ProductTier.PLATINUM);
        assertThat(decision.limit()).isEqualByComparingTo("300000");
    }

    @Test
    void scoringIsDeterministic() {
        ScoringInput input = new ScoringInput(new BigDecimal("650000"), new BigDecimal("15000"),
                EmploymentType.SELF_EMPLOYED, 40, false);
        assertThat(CreditScoringEngine.score(input)).isEqualTo(CreditScoringEngine.score(input));
    }

    @Test
    void highFoirIsRejected() {
        ScoringInput input = new ScoringInput(new BigDecimal("200000"), new BigDecimal("12000"),
                EmploymentType.SALARIED, 30, true);
        ScoreResult result = CreditScoringEngine.score(input);

        assertThat(result.foir()).isGreaterThan(new BigDecimal("0.65"));
        assertThat(CardDecisionPolicy.decide(input, result, new BigDecimal("50000")).status())
                .isEqualTo(CardApplicationStatus.REJECTED);
    }

    @Test
    void borderlineScoreGoesToManualReview() {
        ScoringInput input = new ScoringInput(new BigDecimal("300000"), new BigDecimal("10000"),
                EmploymentType.SELF_EMPLOYED, 23, true);
        ScoreResult result = CreditScoringEngine.score(input);

        // 300 + 100 + FOIR(40%) 80 + 60 + 25 + 50
        assertThat(result.score()).isEqualTo(615);
        CardDecisionPolicy.CardDecision decision = CardDecisionPolicy.decide(input, result, new BigDecimal("50000"));
        assertThat(decision.status()).isEqualTo(CardApplicationStatus.MANUAL_REVIEW);
        assertThat(decision.reason()).isEqualTo("SCORE_600_649");
    }

    @Test
    void underageApplicantIsRejectedAndScoreIsClamped() {
        ScoringInput input = new ScoringInput(BigDecimal.ZERO, new BigDecimal("5000"), EmploymentType.STUDENT, 19,
                false);
        ScoreResult result = CreditScoringEngine.score(input);

        assertThat(result.score()).isBetween(CreditScoringEngine.MIN_SCORE, CreditScoringEngine.MAX_SCORE);
        assertThat(CardDecisionPolicy.decide(input, result, new BigDecimal("10000")).reason())
                .isEqualTo("AGE_OUT_OF_RANGE");
    }

    @Test
    void proposedLimitIsCappedByIncomeMultipleAndTierAndFlooredToThousand() {
        assertThat(CardDecisionPolicy.proposedLimit(ProductTier.CLASSIC, new BigDecimal("500000"),
                new BigDecimal("100000"))).isEqualByComparingTo("41000");
        assertThat(CardDecisionPolicy.proposedLimit(ProductTier.GOLD, new BigDecimal("6000000"),
                new BigDecimal("900000"))).isEqualByComparingTo("200000");
    }

    @Test
    void pointBands() {
        assertThat(CreditScoringEngine.incomePoints(new BigDecimal("2400000"))).isEqualTo(250);
        assertThat(CreditScoringEngine.incomePoints(new BigDecimal("149999"))).isZero();
        assertThat(CreditScoringEngine.foirPoints(new BigDecimal("0.20"))).isEqualTo(200);
        assertThat(CreditScoringEngine.foirPoints(new BigDecimal("0.66"))).isEqualTo(-50);
        assertThat(CreditScoringEngine.agePoints(56)).isEqualTo(25);
        assertThat(CreditScoringEngine.ageOn(LocalDate.of(2000, 6, 15), LocalDate.of(2026, 6, 14))).isEqualTo(25);
    }
}
