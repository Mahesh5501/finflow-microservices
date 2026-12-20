package com.finflow.credit.card.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Set (first time) or change PIN. {@code currentPin} is required once a PIN exists. */
public record PinRequest(
        @Pattern(regexp = "^\\d{4}$", message = "must be 4 digits") String currentPin,
        @NotBlank String newPin
) {
    @Override
    public String toString() {
        return "PinRequest[currentPin=****, newPin=****]";
    }
}
