package com.finflow.credit.card.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Employee decision; {@code approvedLimit} defaults to the requested limit. */
public record LimitDecisionRequest(
        @DecimalMin("10000.00") @Digits(integer = 15, fraction = 2) BigDecimal approvedLimit,
        @Size(max = 255) String note
) {
}
