package com.finflow.identity.security;

import java.util.List;

/**
 * Identity facts signed into the access JWT. {@code customerStatus} is {@code null} for staff users
 * without a customer profile (the claim is then omitted).
 */
public record AccessTokenClaims(
        Long userId,
        String email,
        List<String> roles,
        List<String> permissions,
        List<Long> orgIds,
        String customerStatus
) {
}
