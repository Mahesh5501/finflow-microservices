package com.finflow.wallet.merchant.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Commerce checkout capture. {@code orderId} is the business idempotency key (one capture per order). */
public record CaptureRequest(

        @NotBlank(message = "orderId is required")
        @Size(max = 64, message = "orderId must be at most 64 characters")
        @Pattern(regexp = "[A-Za-z0-9._:-]+", message = "orderId contains invalid characters")
        String orderId,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.00", inclusive = false, message = "Amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "Amount must have at most 4 decimal places")
        BigDecimal amount,

        @Positive(message = "merchantOrgId must be positive")
        Long merchantOrgId,

        @Size(max = 255, message = "description must be at most 255 characters")
        String description
) {
}
