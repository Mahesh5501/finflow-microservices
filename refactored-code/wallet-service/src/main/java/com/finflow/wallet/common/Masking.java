package com.finflow.wallet.common;

/**
 * Masks sensitive values before they reach logs, audit details or event payloads.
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
            return "****";
        }
        return digits.substring(0, 6) + "*".repeat(digits.length() - 10) + digits.substring(digits.length() - 4);
    }

    /** Bank account / reference: keep last 4 only. */
    public static String account(String account) {
        if (account == null) {
            return null;
        }
        String trimmed = account.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "****" + trimmed.substring(trimmed.length() - 4);
    }

    /** {@code john@domain.com -> j***@d***.com}. */
    public static String email(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String domainHead = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return email.charAt(0) + "***@" + (domainHead.isEmpty() ? "" : domainHead.charAt(0)) + "***" + tld;
    }
}
