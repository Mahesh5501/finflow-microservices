package com.finflow.identity.security;

import java.util.List;

/**
 * Who is calling this request — built from the access JWT by {@link JwtAuthFilter}.
 * Controllers read {@code userId} from here; never trust a userId from the request body.
 */
public record AuthenticatedUser(
        Long userId,
        String email,
        List<String> roles,
        List<String> permissions,
        List<Long> orgIds,
        String customerStatus
) {

    public boolean hasPermission(String permission) {
        return permissions != null && permissions.contains(permission);
    }
}
