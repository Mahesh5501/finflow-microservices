package com.finflow.wallet.merchant.dto;

import com.finflow.wallet.merchant.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record RefundResponse(
        Long refundId,
        Long paymentId,
        String orderId,
        Long walletId,
        String refundReference,
        BigDecimal amount,
        BigDecimal refundedTotal,
        BigDecimal refundableAmount,
        PaymentStatus paymentStatus,
        Long journalId,
        BigDecimal walletBalanceAfter,
        Boolean replayed,
        Instant createdAt
) {
}
