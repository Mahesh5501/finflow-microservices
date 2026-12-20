package com.finflow.identity.customer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Body of {@code PUT /api/v1/customers/me}. {@code taxId} is optional (PAN format {@code ABCDE1234F});
 * when present it is stored as HMAC hash + last 4 only.
 */
public record UpdateCustomerProfileRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Pattern(regexp = "\\+?[0-9]{10,15}", message = "phone must be 10-15 digits, optional leading +") String phone,
        @NotNull @Valid AddressDto address,
        @Pattern(regexp = "[A-Za-z]{5}[0-9]{4}[A-Za-z]", message = "taxId must be PAN format ABCDE1234F") String taxId
) {
    @Override
    public String toString() {
        return "UpdateCustomerProfileRequest[fullName=***, dateOfBirth=***, phone=***, address=***, taxId=****]";
    }
}
