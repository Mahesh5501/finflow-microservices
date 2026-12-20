package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.BlockType;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardStatus;

import java.time.Instant;

/** Card view: masked PAN only (BIN + last4). The full PAN and CVV are never returned. */
public record CardResponse(
        Long id,
        Long cardAccountId,
        String maskedPan,
        String last4,
        int expiryMonth,
        int expiryYear,
        CardStatus status,
        BlockType blockType,
        boolean pinSet,
        Instant activatedAt,
        Long replacedByCardId,
        Instant createdAt
) {
    public static CardResponse from(Card card) {
        return new CardResponse(card.getId(), card.getCardAccountId(), card.maskedPan(), card.getLast4(),
                card.getExpiryMonth(), card.getExpiryYear(), card.getStatus(), card.getBlockType(), card.hasPin(),
                card.getActivatedAt(), card.getReplacedByCardId(), card.getCreatedAt());
    }
}
