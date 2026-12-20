package com.finflow.banking.security;

import java.util.List;

/** Caller identity from the identity-service access JWT. */
public record AuthenticatedUser(
        Long userId,
        String email,
        List<String> roles,
        List<String> permissions,
        String customerStatus
) {

    public AuthenticatedUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission) || permissions.contains(Permissions.ADMIN_ALL);
    }

    public boolean canManageAccounts() {
        return hasPermission(Permissions.ACCOUNTS_MANAGE);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    /** Stable actor id for audit, journal created_by and idempotency caller scoping. */
    public String actorId() {
        return "user:" + userId;
    }
}
