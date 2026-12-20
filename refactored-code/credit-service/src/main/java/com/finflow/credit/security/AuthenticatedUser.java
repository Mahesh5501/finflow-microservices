package com.finflow.credit.security;

import java.util.List;

/** Caller identity from the identity-service access JWT (or the internal service principal). */
public record AuthenticatedUser(Long userId, String email, List<String> roles, List<String> permissions,
                                String customerStatus) {

    public static final String INTERNAL_AUTHORITY = "internal:call";

    public AuthenticatedUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }

    public static AuthenticatedUser internal() {
        return new AuthenticatedUser(null, null, List.of("SERVICE"), List.of(INTERNAL_AUTHORITY), null);
    }

    public boolean has(String permission) {
        return permissions.contains(permission);
    }

    public boolean isInternal() {
        return permissions.contains(INTERNAL_AUTHORITY);
    }

    /** Audit actor: user id or {@code internal}; never e-mail (PII). */
    public String actor() {
        return userId != null ? String.valueOf(userId) : "internal";
    }
}
