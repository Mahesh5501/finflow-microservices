package com.finflow.commerce.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Reads the current caller from the security context for cross-cutting checks (admin override, audit actor).
 * Background jobs have no authentication and are reported as {@code system}.
 */
public final class CallerContext {

    public static final String ADMIN_ALL = "admin:all";

    private CallerContext() {
    }

    public static boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (ADMIN_ALL.equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    public static String actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return "user:" + user.userId();
        }
        return "system";
    }
}
