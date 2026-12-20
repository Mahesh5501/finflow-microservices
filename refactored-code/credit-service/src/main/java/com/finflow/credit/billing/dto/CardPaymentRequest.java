package com.finflow.credit.billing.dto;

import com.finflow.credit.billing.domain.CardPayment;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** MINIMUM / FULL derive the amount; CUSTOM requires {@code amount}. */
public record CardPaymentRequest(
        @NotBlank @Size(max = 64) String sourceAccountId,
        @NotNull CardPayment.Type paymentType,
        @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount
) {
}
