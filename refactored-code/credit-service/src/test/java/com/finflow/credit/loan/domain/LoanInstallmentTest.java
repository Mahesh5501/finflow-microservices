package com.finflow.credit.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class LoanInstallmentTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final LocalDate DUE = LocalDate.of(2026, 2, 1);

    private static LoanInstallment installment() {
        EmiCalculator.PlannedInstallment plan = new EmiCalculator.PlannedInstallment(1, new BigDecimal("100000.00"),
                new BigDecimal("7884.88"), new BigDecimal("1000.00"), new BigDecimal("8884.88"),
                new BigDecimal("92115.12"));
        return new LoanInstallment(1L, plan, DUE, NOW);
    }

    @Test
    void overdueLeviesTwoPercentPenaltyOnce() {
        LoanInstallment installment = installment();

        BigDecimal first = installment.markOverdue(new BigDecimal("0.02"), NOW);
        BigDecimal second = installment.markOverdue(new BigDecimal("0.02"), NOW);

        assertThat(first).isEqualByComparingTo("177.70");
        assertThat(second).isEqualByComparingTo("0");
        assertThat(installment.getStatus()).isEqualTo(LoanInstallment.Status.OVERDUE);
        assertThat(installment.amountDue()).isEqualByComparingTo("9062.58");
    }

    @Test
    void paymentAllocatesPenaltyThenInterestThenPrincipal() {
        LoanInstallment installment = installment();
        installment.markOverdue(new BigDecimal("0.02"), NOW);

        LoanInstallment.Allocation partial = installment.pay(new BigDecimal("1000.00"), DUE, NOW);
        assertThat(partial.penalty()).isEqualByComparingTo("177.70");
        assertThat(partial.interest()).isEqualByComparingTo("822.30");
        assertThat(partial.principal()).isEqualByComparingTo("0");
        assertThat(installment.getStatus()).isEqualTo(LoanInstallment.Status.OVERDUE);

        LoanInstallment.Allocation rest = installment.pay(new BigDecimal("10000.00"), DUE, NOW);
        assertThat(rest.interest()).isEqualByComparingTo("177.70");
        assertThat(rest.principal()).isEqualByComparingTo("7884.88");
        assertThat(rest.total()).isEqualByComparingTo("8062.58");
        assertThat(installment.getStatus()).isEqualTo(LoanInstallment.Status.PAID);
        assertThat(installment.amountDue()).isEqualByComparingTo("0");
    }
}
