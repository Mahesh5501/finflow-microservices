package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.CardApplication;
import com.finflow.credit.card.domain.CardApplicationStatus;
import com.finflow.credit.card.domain.ProductTier;

import java.math.BigDecimal;
import java.time.Instant;

public record CardApplicationResponse(
        Long id,
        Long customerUserId,
        CardApplicationStatus status,
        int score,
        ProductTier productTier,
        BigDecimal approvedLimit,
        BigDecimal apr,
        String decisionReason,
        Long cardAccountId,
        CardResponse card,
        Instant createdAt,
        Instant reviewedAt
) {
    public static CardApplicationResponse from(CardApplication app, CardResponse card) {
        return new CardApplicationResponse(app.getId(), app.getCustomerUserId(), app.getStatus(), app.getScore(),
                app.getProductTier(), app.getApprovedLimit(), app.getApr(), app.getDecisionReason(),
                app.getCardAccountId(), card, app.getCreatedAt(), app.getReviewedAt());
    }
}
