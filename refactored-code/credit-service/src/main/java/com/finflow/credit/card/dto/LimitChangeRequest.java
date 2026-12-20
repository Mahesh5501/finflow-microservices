package com.finflow.credit.card.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record LimitChangeRequest(
        @NotNull @DecimalMin("10000.00") @Digits(integer = 15, fraction = 2) BigDecimal requestedLimit,
        @Size(max = 255) String reason
) {
}
