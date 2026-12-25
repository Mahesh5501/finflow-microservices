package com.finflow.common.money;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MoneyAmountsTest {

    @Test
    @Disabled
    void convertsLedgerScaleToWalletScale() {
        assertEquals(new BigDecimal("10.13"), MoneyAmounts.toWallet(new BigDecimal("10.1250")));
    }

    @Test
    void convertsWalletScaleToLedgerScale() {
        assertEquals(new BigDecimal("10.1300"), MoneyAmounts.toLedger(new BigDecimal("10.13")));
    }
}
