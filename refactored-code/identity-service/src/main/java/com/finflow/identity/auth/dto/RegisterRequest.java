package com.finflow.identity.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code POST /api/v1/auth/register}. {@code fullName} is optional (can be completed
 * later via {@code PUT /api/v1/customers/me}) and is carried on {@code identity.customer.registered}.
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 72, message = "Password must be 8–72 characters") String password,
        @Size(max = 150) String fullName
) {
    @Override
    public String toString() {
        return "RegisterRequest[email=***, password=***, fullName=***]";
    }
}
