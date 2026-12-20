package com.finflow.credit.card.dto;

public record PinChangeResponse(Long cardId, String last4, String result) {
}
