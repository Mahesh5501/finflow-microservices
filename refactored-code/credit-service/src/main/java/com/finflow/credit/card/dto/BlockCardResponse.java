package com.finflow.credit.card.dto;

/** {@code replacementCard} is present when a LOST/STOLEN block issued a new card on the same account. */
public record BlockCardResponse(CardResponse card, CardResponse replacementCard) {
}
