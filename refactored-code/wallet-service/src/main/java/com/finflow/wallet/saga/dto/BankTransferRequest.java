package com.finflow.wallet.saga.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Body for load-from-bank / unload-to-bank. {@code accountId} is the core-banking account id (ownership checked there). */
public record BankTransferRequest(

        @NotBlank(message = "accountId is required")
        @Size(max = 64, message = "accountId must be at most 64 characters")
        @Pattern(regexp = "[A-Za-z0-9-]+", message = "accountId contains invalid characters")
        String accountId,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.00", inclusive = false, message = "Amount must be greater than zero")
        @Digits(integer = 15, fraction = 2, message = "Amount must have at most 2 decimal places")
        BigDecimal amount
) {
}
