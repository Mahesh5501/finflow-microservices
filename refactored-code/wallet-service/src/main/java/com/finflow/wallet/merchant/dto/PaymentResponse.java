package com.finflow.wallet.merchant.dto;

import com.finflow.wallet.merchant.PaymentStatus;
import com.finflow.wallet.merchant.WalletPayment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        Long paymentId,
        String orderId,
        Long walletId,
        Long merchantOrgId,
        BigDecimal amount,
        BigDecimal refundedAmount,
        BigDecimal refundableAmount,
        String currency,
        PaymentStatus status,
        Long captureJournalId,
        BigDecimal walletBalanceAfter,
        Boolean replayed,
        Instant createdAt
) {

    public static PaymentResponse from(WalletPayment p, BigDecimal walletBalanceAfter, boolean replayed) {
        return new PaymentResponse(
                p.getId(),
                p.getOrderId(),
                p.getWalletId(),
                p.getMerchantOrgId(),
                p.getAmount(),
                p.getRefundedAmount(),
                p.refundable(),
                p.getCurrency(),
                p.getStatus(),
                p.getCaptureJournalId(),
                walletBalanceAfter,
                replayed,
                p.getCreatedAt()
        );
    }
}
