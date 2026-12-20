package com.finflow.identity.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AddressDto(
        @NotBlank @Size(max = 200) String line1,
        @Size(max = 200) String line2,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 100) String state,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9 \\-]{3,20}", message = "postalCode is invalid") String postalCode,
        @Pattern(regexp = "[A-Z]{2}", message = "country must be ISO 3166-1 alpha-2") String country
) {
}
