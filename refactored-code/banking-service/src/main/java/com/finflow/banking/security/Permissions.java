package com.finflow.banking.security;

public final class Permissions {

    public static final String ACCOUNTS_READ = "accounts:read";
    public static final String ACCOUNTS_WRITE = "accounts:write";
    public static final String ACCOUNTS_MANAGE = "accounts:manage";
    public static final String AUDIT_READ = "audit:read";
    public static final String ADMIN_ALL = "admin:all";
    /** Granted only by {@link InternalTokenFilter} for /internal/** calls. */
    public static final String INTERNAL_SERVICE = "internal:service";

    private Permissions() {
    }
}
