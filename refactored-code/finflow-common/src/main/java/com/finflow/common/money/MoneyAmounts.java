package com.finflow.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Shared money scales. Wallet movements use scale 2. Core-banking and commerce ledgers use scale 4.
 * Rounding is {@link RoundingMode#HALF_EVEN}. Never use floating-point money.
 */
public final class MoneyAmounts {

    public static final int WALLET_SCALE = 2;
    public static final int LEDGER_SCALE = 4;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;

    private MoneyAmounts() {
    }

    public static BigDecimal scale(BigDecimal amount, int scale) {
        if (amount == null) {
            throw new IllegalArgumentException("amount is required");
        }
        return amount.setScale(scale, ROUNDING);
    }

    public static BigDecimal toWallet(BigDecimal amount) {
        return scale(amount, WALLET_SCALE);
    }

    public static BigDecimal toLedger(BigDecimal amount) {
        return scale(amount, LEDGER_SCALE);
    }
}
