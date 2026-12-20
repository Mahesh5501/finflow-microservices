package com.finflow.identity.customer.dto;

import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.domain.KycStatus;

import java.time.Instant;
import java.time.LocalDate;

/** Customer profile view. {@code taxIdMasked} is {@code "******1234"}; the full tax id is never returned. */
public record CustomerProfileResponse(
        Long userId,
        String email,
        String fullName,
        LocalDate dateOfBirth,
        String phone,
        AddressDto address,
        String taxIdMasked,
        CustomerStatus status,
        String statusReason,
        KycStatus kycStatus,
        Instant createdAt,
        Instant updatedAt
) {
}
