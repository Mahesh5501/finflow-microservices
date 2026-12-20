package com.finflow.wallet.saga;

import java.math.BigDecimal;

/** Parsed {@code banking.wallet-load|unload.completed|failed} reply (blueprint payload + envelope eventId). */
public record BankingReply(
        String eventId,
        String eventType,
        String sagaId,
        Long walletId,
        String accountId,
        BigDecimal amount,
        String reason
) {
}
