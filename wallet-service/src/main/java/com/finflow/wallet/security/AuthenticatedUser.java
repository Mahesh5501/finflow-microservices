package com.finflow.wallet.security;

import java.util.List;

/**
 * Caller identity from the identity-service access JWT.
 *
 * @param customerStatus JWT {@code customerStatus} claim; anything other than {@code ACTIVE} gets restricted limits
 */
public record AuthenticatedUser(
        Long userId,
        String email,
        List<String> roles,
        List<String> permissions,
        List<Long> orgIds,
        String customerStatus
) {

    public static final String STATUS_ACTIVE = "ACTIVE";

    public AuthenticatedUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        orgIds = orgIds == null ? List.of() : List.copyOf(orgIds);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    public boolean isKycActive() {
        return STATUS_ACTIVE.equalsIgnoreCase(customerStatus);
    }

    public String actor() {
        return "user:" + userId;
    }
}
