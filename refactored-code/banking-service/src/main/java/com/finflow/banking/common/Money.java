package com.finflow.banking.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Money {

    public static final int SCALE = 4;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE, ROUNDING);

    private Money() {
    }

    public static BigDecimal of(BigDecimal value) {
        return value == null ? ZERO : value.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw BankingException.badRequest("INVALID_AMOUNT", field + " must be greater than zero");
        }
        if (value.stripTrailingZeros().scale() > SCALE) {
            throw BankingException.badRequest("INVALID_AMOUNT", field + " supports at most " + SCALE + " decimal places");
        }
        return of(value);
    }
}
