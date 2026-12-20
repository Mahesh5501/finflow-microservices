package com.finflow.credit.card.dto;

import com.finflow.credit.card.domain.ProductTier;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Employee approval of a MANUAL_REVIEW application; null fields fall back to the automated proposal. */
public record ApproveApplicationRequest(
        @DecimalMin("10000.00") @Digits(integer = 15, fraction = 2) BigDecimal creditLimit,
        ProductTier productTier,
        @Size(max = 255) String note
) {
}
