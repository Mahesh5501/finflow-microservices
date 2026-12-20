package com.finflow.credit.billing.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BillingCalculatorTest {

    private static final BigDecimal FIVE_PERCENT = new BigDecimal("0.05");
    private static final BigDecimal FLOOR = new BigDecimal("200");

    @ParameterizedTest
    @CsvSource({"10000,500.00", "1000,200.00", "150,150.00", "0,0", "-50,0", "123456.78,6172.84"})
    void minimumDueIsFivePercentWithFloorCappedAtTotal(String total, String expected) {
        assertThat(BillingCalculator.minimumDue(new BigDecimal(total), FIVE_PERCENT, FLOOR))
                .isEqualByComparingTo(expected);
    }

    @Test
    void dueDateIsTwentyDaysAfterStatement() {
        assertThat(BillingCalculator.dueDate(LocalDate.of(2026, 1, 15), 20)).isEqualTo(LocalDate.of(2026, 2, 4));
    }

    @Test
    void interestIsDailyBalanceSumTimesAprOver365() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 1, 30);
        BigDecimal sum = BillingCalculator.dailyBalanceSum(new BigDecimal("10000"), List.of(), from, to);

        assertThat(sum).isEqualByComparingTo("300000");
        assertThat(BillingCalculator.interest(sum, new BigDecimal("0.36"))).isEqualByComparingTo("295.89");
        assertThat(BillingCalculator.averageDailyBalance(sum, 30)).isEqualByComparingTo("10000");
    }

    @Test
    void dailyBalancesFollowPostingsAndIgnoreCreditBalances() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        List<BillingCalculator.DailyPosting> postings = List.of(
                new BillingCalculator.DailyPosting(LocalDate.of(2026, 1, 3), new BigDecimal("1000")),
                new BillingCalculator.DailyPosting(LocalDate.of(2026, 1, 5), new BigDecimal("-3000")));

        BigDecimal sum = BillingCalculator.dailyBalanceSum(BigDecimal.ZERO, postings, from, LocalDate.of(2026, 1, 6));

        // day1 0, day2 0, day3 1000, day4 1000, day5 -2000 (0), day6 -2000 (0)
        assertThat(sum).isEqualByComparingTo("2000");
    }

    @Test
    void noInterestOnZeroBalanceOrZeroApr() {
        assertThat(BillingCalculator.interest(BigDecimal.ZERO, new BigDecimal("0.36"))).isEqualByComparingTo("0");
        assertThat(BillingCalculator.interest(new BigDecimal("1000"), BigDecimal.ZERO)).isEqualByComparingTo("0");
    }

    @ParameterizedTest
    @CsvSource({"500,0", "500.01,400", "5000,400", "7500,750", "25000,950", "50000,1100", "50000.01,1300"})
    void lateFeeSlabs(String totalDue, String fee) {
        assertThat(BillingCalculator.lateFee(new BigDecimal(totalDue))).isEqualByComparingTo(fee);
    }
}
