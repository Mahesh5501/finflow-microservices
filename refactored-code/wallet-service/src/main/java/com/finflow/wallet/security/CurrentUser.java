package com.finflow.wallet.security;

import com.finflow.wallet.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;

/** Extracts the {@link AuthenticatedUser} principal set by {@link JwtAuthFilter}. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static AuthenticatedUser of(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Valid Bearer access token required");
    }
}
