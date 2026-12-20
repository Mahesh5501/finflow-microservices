package com.finflow.credit.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Money {

    public static final int SCALE = 4;
    /** Customer-facing amounts (interest, fees, EMI, minimum due) are rounded to paise. */
    public static final int CURRENCY_SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE, ROUNDING);

    private Money() {
    }

    public static BigDecimal of(BigDecimal value) {
        return value == null ? ZERO : value.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal of(String value) {
        return of(new BigDecimal(value));
    }

    public static BigDecimal paise(BigDecimal value) {
        return value.setScale(CURRENCY_SCALE, ROUNDING).setScale(SCALE, ROUNDING);
    }

    public static BigDecimal positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw ApiException.badRequest("INVALID_AMOUNT", field + " must be greater than zero");
        }
        if (value.stripTrailingZeros().scale() > CURRENCY_SCALE) {
            throw ApiException.badRequest("INVALID_AMOUNT", field + " supports at most " + CURRENCY_SCALE + " decimal places");
        }
        return of(value);
    }

    public static BigDecimal nonNegative(BigDecimal value, String field) {
        if (value == null) {
            return ZERO;
        }
        if (value.signum() < 0) {
            throw ApiException.badRequest("INVALID_AMOUNT", field + " must not be negative");
        }
        return of(value);
    }

    public static BigDecimal min(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    public static BigDecimal max(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    public static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }
}
