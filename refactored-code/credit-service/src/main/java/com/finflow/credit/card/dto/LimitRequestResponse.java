package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.CardLimitRequest;
import com.finflow.credit.card.domain.LimitRequestStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record LimitRequestResponse(
        Long id,
        Long cardAccountId,
        Long customerUserId,
        BigDecimal currentLimit,
        BigDecimal requestedLimit,
        BigDecimal approvedLimit,
        LimitRequestStatus status,
        String reason,
        String decisionNote,
        Instant createdAt,
        Instant reviewedAt
) {
    public static LimitRequestResponse from(CardLimitRequest r) {
        return new LimitRequestResponse(r.getId(), r.getCardAccountId(), r.getCustomerUserId(), r.getCurrentLimit(),
                r.getRequestedLimit(), r.getApprovedLimit(), r.getStatus(), r.getReason(), r.getDecisionNote(),
                r.getCreatedAt(), r.getReviewedAt());
    }
}
