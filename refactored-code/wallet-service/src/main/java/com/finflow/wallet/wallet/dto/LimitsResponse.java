package com.finflow.wallet.wallet.dto;

import java.math.BigDecimal;

/** Effective (KYC-tiered) limits and today's usage for one wallet. */
public record LimitsResponse(
        Long walletId,
        String tier,
        BigDecimal perTransactionMax,
        BigDecimal dailyDebitLimit,
        BigDecimal dailyDebitUsed,
        BigDecimal dailyDebitRemaining,
        BigDecimal maxBalance,
        BigDecimal balance
) {
}
