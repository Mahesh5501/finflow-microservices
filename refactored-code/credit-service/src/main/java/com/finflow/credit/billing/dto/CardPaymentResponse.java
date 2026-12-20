package com.finflow.credit.billing.dto;

import com.finflow.credit.billing.domain.CardPayment;
import com.finflow.credit.common.Masking;

import java.math.BigDecimal;
import java.time.Instant;

public record CardPaymentResponse(
        Long id,
        Long cardAccountId,
        Long statementId,
        String sourceAccountMasked,
        CardPayment.Type paymentType,
        BigDecimal amount,
        String currency,
        CardPayment.Status status,
        String failureReason,
        String bankRequestId,
        Instant createdAt,
        Instant completedAt
) {
    public static CardPaymentResponse from(CardPayment p) {
        return new CardPaymentResponse(p.getId(), p.getCardAccountId(), p.getStatementId(),
                Masking.account(p.getSourceAccountId()), p.getPaymentType(), p.getAmount(), p.getCurrency(),
                p.getStatus(), p.getFailureReason(), p.getBankRequestId(), p.getCreatedAt(), p.getCompletedAt());
    }
}
