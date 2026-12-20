package com.finflow.credit.security;

import com.finflow.credit.common.ApiException;

public final class Permissions {

    public static final String CARDS_READ = "cards:read";
    public static final String CARDS_WRITE = "cards:write";
    public static final String CARDS_MANAGE = "cards:manage";
    public static final String LOANS_READ = "loans:read";
    public static final String LOANS_WRITE = "loans:write";
    public static final String LOANS_MANAGE = "loans:manage";

    private Permissions() {
    }

    /**
     * Ownership check: the caller must own the resource unless it holds the managing permission.
     * Returns 404 (not 403) so resource ids cannot be enumerated.
     */
    public static void requireOwnerOrManager(AuthenticatedUser user, Long ownerUserId, String managePermission,
                                             String resource) {
        if (user.isInternal() || user.has(managePermission)) {
            return;
        }
        if (user.userId() == null || !user.userId().equals(ownerUserId)) {
            throw ApiException.notFound(resource);
        }
    }

    /** Strict ownership: only the resource owner (e.g. activation, PIN). */
    public static void requireOwner(AuthenticatedUser user, Long ownerUserId, String resource) {
        if (user.userId() == null || !user.userId().equals(ownerUserId)) {
            throw ApiException.notFound(resource);
        }
    }
}
