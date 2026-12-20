package com.finflow.wallet.merchant.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Full (amount omitted → remaining refundable) or partial refund.
 * {@code refundReference} dedupes refunds per payment; defaults to the Idempotency-Key.
 */
public record RefundRequest(

        @DecimalMin(value = "0.00", inclusive = false, message = "Amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "Amount must have at most 4 decimal places")
        BigDecimal amount,

        @Size(max = 255, message = "reason must be at most 255 characters")
        String reason,

        @Size(max = 64, message = "refundReference must be at most 64 characters")
        @Pattern(regexp = "[A-Za-z0-9._:-]*", message = "refundReference contains invalid characters")
        String refundReference
) {
}
