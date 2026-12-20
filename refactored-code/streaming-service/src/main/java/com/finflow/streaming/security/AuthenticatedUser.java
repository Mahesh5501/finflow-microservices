package com.finflow.streaming.security;

import java.util.List;

public record AuthenticatedUser(Long userId, List<String> permissions) {

    public AuthenticatedUser {
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }

    public boolean has(String permission) {
        return permissions.contains(permission) || permissions.contains("admin:all");
    }
}
