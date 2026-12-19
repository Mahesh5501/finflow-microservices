package com.finflow.identity.auth.dto;

import java.util.List;

/**
 * Login / refresh response — access JWT (RS256, 15 min) + opaque rotating refresh token.
 * Client sends access as {@code Authorization: Bearer ...}; each refresh returns a NEW refresh token
 * and the previous one becomes invalid (replaying it revokes the whole session family).
 */
public record AuthenticationResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds,
        Long userId,
        String email,
        List<Long> orgIds,
        List<String> permissions,
        List<String> roles,
        String customerStatus
) {
    @Override
    public String toString() {
        return "AuthenticationResponse[accessToken=***, refreshToken=***, userId=" + userId + "]";
    }
}
