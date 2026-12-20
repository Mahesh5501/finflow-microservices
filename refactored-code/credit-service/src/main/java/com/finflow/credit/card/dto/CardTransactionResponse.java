package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.CardTransaction;
import com.finflow.credit.card.domain.CardTransactionType;
import com.finflow.credit.card.domain.Direction;

import java.math.BigDecimal;
import java.time.Instant;

public record CardTransactionResponse(
        Long id,
        Long cardAccountId,
        Long cardId,
        CardTransactionType type,
        Direction direction,
        BigDecimal amount,
        String currency,
        String merchantName,
        String merchantCategory,
        String merchantReference,
        Long originalTransactionId,
        String description,
        BigDecimal outstandingAfter,
        Long statementId,
        Instant postedAt,
        boolean duplicate
) {
    public static CardTransactionResponse from(CardTransaction t, boolean duplicate) {
        return new CardTransactionResponse(t.getId(), t.getCardAccountId(), t.getCardId(), t.getType(),
                t.getDirection(), t.getAmount(), t.getCurrency(), t.getMerchantName(), t.getMerchantCategory(),
                t.getMerchantReference(), t.getOriginalTransactionId(), t.getDescription(), t.getOutstandingAfter(),
                t.getStatementId(), t.getPostedAt(), duplicate);
    }

    public static CardTransactionResponse from(CardTransaction t) {
        return from(t, false);
    }
}
