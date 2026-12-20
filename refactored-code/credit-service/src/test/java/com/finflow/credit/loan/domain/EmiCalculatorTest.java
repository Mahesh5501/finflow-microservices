package com.finflow.credit.loan.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmiCalculatorTest {

    @Test
    void emiForOneLakhAtTwelvePercentOverTwelveMonths() {
        assertThat(EmiCalculator.emi(new BigDecimal("100000"), new BigDecimal("0.12"), 12))
                .isEqualByComparingTo("8884.88");
    }

    @Test
    void zeroRateSplitsPrincipalEvenly() {
        assertThat(EmiCalculator.emi(new BigDecimal("12000"), BigDecimal.ZERO, 12)).isEqualByComparingTo("1000.00");
    }

    @ParameterizedTest
    @CsvSource({"100000,0.12,12", "250000,0.105,36", "999999.99,0.14,84", "10000,0.18,6", "50000,0,7"})
    void amortisationRepaysExactPrincipalAndClosesAtZero(String principal, String rate, int months) {
        BigDecimal p = new BigDecimal(principal);
        List<EmiCalculator.PlannedInstallment> plan = EmiCalculator.amortize(p, new BigDecimal(rate), months);

        assertThat(plan).hasSize(months);
        BigDecimal principalSum = plan.stream().map(EmiCalculator.PlannedInstallment::principal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(principalSum).isEqualByComparingTo(p);
        assertThat(plan.get(months - 1).closingPrincipal()).isEqualByComparingTo("0");
        for (int i = 1; i < plan.size(); i++) {
            assertThat(plan.get(i).openingPrincipal()).isEqualByComparingTo(plan.get(i - 1).closingPrincipal());
        }
        BigDecimal paid = plan.stream().map(EmiCalculator.PlannedInstallment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(paid).isEqualByComparingTo(principalSum.add(EmiCalculator.totalInterest(plan)));
    }

    @Test
    void scheduleInstallmentsEqualEmiExceptRoundingOnLast() {
        List<EmiCalculator.PlannedInstallment> plan =
                EmiCalculator.amortize(new BigDecimal("100000"), new BigDecimal("0.12"), 12);

        plan.subList(0, 11).forEach(row -> assertThat(row.amount()).isEqualByComparingTo("8884.88"));
        assertThat(plan.get(0).interest()).isEqualByComparingTo("1000.00");
        assertThat(plan.get(0).principal()).isEqualByComparingTo("7884.88");
        assertThat(plan.get(11).amount().subtract(new BigDecimal("8884.88")).abs())
                .isLessThanOrEqualTo(new BigDecimal("0.10"));
    }

    @Test
    void principalForEmiInvertsTheEmiFormula() {
        BigDecimal principal = EmiCalculator.principalForEmi(new BigDecimal("8884.88"), new BigDecimal("0.12"), 12);
        assertThat(principal.subtract(new BigDecimal("100000")).abs()).isLessThanOrEqualTo(new BigDecimal("0.10"));
        assertThat(EmiCalculator.principalForEmi(new BigDecimal("-1"), new BigDecimal("0.12"), 12))
                .isEqualByComparingTo("0");
    }

    @Test
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.ZERO, new BigDecimal("0.1"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.TEN, new BigDecimal("-0.1"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.TEN, new BigDecimal("0.1"), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
