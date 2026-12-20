package com.finflow.wallet.wallet.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Wallet-to-wallet transfer: exactly one of {@code toWalletId} or {@code recipientUserId}. */
public record TransferRequest(

        @Positive(message = "toWalletId must be positive")
        Long toWalletId,

        @Positive(message = "recipientUserId must be positive")
        Long recipientUserId,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.00", inclusive = false, message = "Amount must be greater than zero")
        @Digits(integer = 15, fraction = 2, message = "Amount must have at most 2 decimal places")
        BigDecimal amount,

        @Size(max = 140, message = "note must be at most 140 characters")
        String note
) {

    @JsonIgnore
    @AssertTrue(message = "Provide exactly one of toWalletId or recipientUserId")
    public boolean isExactlyOneRecipient() {
        return (toWalletId == null) != (recipientUserId == null);
    }
}
