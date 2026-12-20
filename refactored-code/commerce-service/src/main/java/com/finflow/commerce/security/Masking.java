package com.finflow.commerce.security;

/**
 * Log-safe rendering of sensitive values (blueprint section 3). Never log raw tokens, PAN, emails or accounts.
 */
public final class Masking {

    private Masking() {
    }

    /** {@code 4111111111111111 -> 411111******1111}. */
    public static String pan(String pan) {
        if (pan == null) {
            return null;
        }
        String digits = pan.replaceAll("\\s", "");
        if (digits.length() < 10) {
            return "*".repeat(digits.length());
        }
        return digits.substring(0, 6) + "*".repeat(digits.length() - 10) + digits.substring(digits.length() - 4);
    }

    /** Keeps the last 4 characters only. */
    public static String account(String account) {
        if (account == null) {
            return null;
        }
        if (account.length() <= 4) {
            return "****";
        }
        return "*".repeat(account.length() - 4) + account.substring(account.length() - 4);
    }

    /** {@code john@domain.com -> j***@d***.com}. */
    public static String email(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String tld = dot > 0 ? domain.substring(dot) : "";
        String domainHead = dot > 0 ? domain.substring(0, dot) : domain;
        return email.charAt(0) + "***@" + (domainHead.isEmpty() ? "" : domainHead.charAt(0)) + "***" + tld;
    }

    /** Bearer tokens are never logged; only their presence. */
    public static String token(String token) {
        return token == null || token.isBlank() ? "<none>" : "<redacted>";
    }
}
