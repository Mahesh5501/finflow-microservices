package com.finflow.credit.card.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Simulated merchant authorization; idempotent on {@code merchantReference} per card account. */
public record PurchaseRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount,
        @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @NotBlank @Size(max = 128) String merchantName,
        @Pattern(regexp = "^\\d{4}$", message = "must be a 4-digit MCC") String merchantCategory,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String merchantReference,
        @Size(max = 255) String description
) {
}
