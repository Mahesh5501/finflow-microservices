package com.finflow.credit.billing.domain;

import com.finflow.credit.common.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure billing rules (blueprint §8).
 * <ul>
 *   <li>totalDue = previous balance − payments/credits + purchases/debits + fees + interest (floored at 0)</li>
 *   <li>minimumDue = min(totalDue, max(5% × totalDue, ₹200)); 0 when nothing is due</li>
 *   <li>dueDate = statementDate + 20 days</li>
 *   <li>interest = Σ(daily closing balance, floored at 0) × APR / 365 — i.e. average daily balance × APR/365 × days;
 *       charged only when the previous statement was not paid in full</li>
 *   <li>late fee slab on totalDue when minimum due is unpaid by the due date</li>
 * </ul>
 */
public final class BillingCalculator {

    private static final BigDecimal DAYS_IN_YEAR = BigDecimal.valueOf(365);

    public record DailyPosting(LocalDate date, BigDecimal signedAmount) {
    }

    private BillingCalculator() {
    }

    public static BigDecimal minimumDue(BigDecimal totalDue, BigDecimal percent, BigDecimal floor) {
        if (totalDue == null || totalDue.signum() <= 0) {
            return Money.ZERO;
        }
        BigDecimal byPercent = totalDue.multiply(percent).setScale(Money.CURRENCY_SCALE, RoundingMode.HALF_EVEN);
        return Money.of(Money.min(totalDue, Money.max(byPercent, floor)));
    }

    public static LocalDate dueDate(LocalDate statementDate, int dueDays) {
        return statementDate.plusDays(dueDays);
    }

    /**
     * Sum of end-of-day balances over [from, to]. Postings dated before {@code from} count from day one;
     * negative (credit) balances contribute zero.
     */
    public static BigDecimal dailyBalanceSum(BigDecimal openingBalance, List<DailyPosting> postings, LocalDate from,
                                             LocalDate to) {
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        for (DailyPosting posting : postings) {
            LocalDate day = posting.date().isBefore(from) ? from : posting.date();
            byDay.merge(day, posting.signedAmount(), BigDecimal::add);
        }
        BigDecimal balance = openingBalance;
        BigDecimal sum = BigDecimal.ZERO;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            balance = balance.add(byDay.getOrDefault(day, BigDecimal.ZERO));
            if (balance.signum() > 0) {
                sum = sum.add(balance);
            }
        }
        return sum;
    }

    public static BigDecimal averageDailyBalance(BigDecimal dailyBalanceSum, long days) {
        if (days <= 0) {
            return Money.ZERO;
        }
        return dailyBalanceSum.divide(BigDecimal.valueOf(days), MathContext.DECIMAL128)
                .setScale(Money.SCALE, RoundingMode.HALF_EVEN);
    }

    /** Interest = Σ daily balances × APR / 365, rounded to paise. */
    public static BigDecimal interest(BigDecimal dailyBalanceSum, BigDecimal apr) {
        if (dailyBalanceSum.signum() <= 0 || apr.signum() <= 0) {
            return Money.ZERO;
        }
        BigDecimal value = dailyBalanceSum.multiply(apr, MathContext.DECIMAL128).divide(DAYS_IN_YEAR, MathContext.DECIMAL128);
        return Money.paise(value);
    }

    /**
     * Late fee slab by statement total due: ≤500: 0, ≤5,000: 400, ≤10,000: 750, ≤25,000: 950, ≤50,000: 1,100,
     * above: 1,300.
     */
    public static BigDecimal lateFee(BigDecimal totalDue) {
        if (totalDue.compareTo(new BigDecimal("500")) <= 0) {
            return Money.ZERO;
        }
        if (totalDue.compareTo(new BigDecimal("5000")) <= 0) {
            return Money.of("400");
        }
        if (totalDue.compareTo(new BigDecimal("10000")) <= 0) {
            return Money.of("750");
        }
        if (totalDue.compareTo(new BigDecimal("25000")) <= 0) {
            return Money.of("950");
        }
        if (totalDue.compareTo(new BigDecimal("50000")) <= 0) {
            return Money.of("1100");
        }
        return Money.of("1300");
    }
}
