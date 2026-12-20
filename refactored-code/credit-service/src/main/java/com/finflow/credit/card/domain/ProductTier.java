package com.finflow.credit.card.domain;

import java.math.BigDecimal;

/** Card products: APR (annual, fraction), limit as a multiple of monthly income, and an absolute cap. */
public enum ProductTier {
    CLASSIC(new BigDecimal("0.420000"), 1, new BigDecimal("75000")),
    GOLD(new BigDecimal("0.360000"), 2, new BigDecimal("200000")),
    PLATINUM(new BigDecimal("0.300000"), 3, new BigDecimal("500000"));

    private final BigDecimal apr;
    private final int incomeMultiple;
    private final BigDecimal limitCap;

    ProductTier(BigDecimal apr, int incomeMultiple, BigDecimal limitCap) {
        this.apr = apr;
        this.incomeMultiple = incomeMultiple;
        this.limitCap = limitCap;
    }

    public BigDecimal apr() {
        return apr;
    }

    public int incomeMultiple() {
        return incomeMultiple;
    }

    public BigDecimal limitCap() {
        return limitCap;
    }

    public static ProductTier forScore(int score) {
        if (score >= 750) {
            return PLATINUM;
        }
        if (score >= 700) {
            return GOLD;
        }
        return CLASSIC;
    }
}
