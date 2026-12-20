package com.finflow.credit.card.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Simulated possession check: the customer proves they hold the plastic by quoting last4 + expiry. */
public record ActivateCardRequest(
        @NotNull @Pattern(regexp = "^\\d{4}$") String last4,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(2000) @Max(2100) Integer expiryYear
) {
}
