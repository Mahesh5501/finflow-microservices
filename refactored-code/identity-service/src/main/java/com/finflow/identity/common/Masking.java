package com.finflow.identity.common;

/**
 * Display/log masking helpers (blueprint section 3). Never log raw passwords, tokens,
 * PAN, document numbers or full account numbers — mask with these first.
 */
public final class Masking {

    private Masking() {
    }

    /** {@code "4111111111111111" -> "411111******1111"}. */
    public static String pan(String pan) {
        String digits = digitsOnly(pan);
        if (digits.length() < 10) {
            return stars(digits.length());
        }
        return digits.substring(0, 6) + stars(digits.length() - 10) + digits.substring(digits.length() - 4);
    }

    /** Account number -> last 4 only, e.g. {@code "****6789"}. */
    public static String account(String accountNumber) {
        return lastFour(accountNumber);
    }

    /** {@code "john@domain.com" -> "j***@d***.com"}. */
    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String domainName = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return local.charAt(0) + "***@" + (domainName.isEmpty() ? "" : domainName.charAt(0)) + "***" + tld;
    }

    /** Any identifier -> {@code "****1234"}; short values are fully masked. */
    public static String lastFour(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "****" + trimmed.substring(trimmed.length() - 4);
    }

    /** Rendering for values of which only the last 4 are stored (tax id, document number). */
    public static String fromLast4(String last4) {
        return last4 == null || last4.isBlank() ? null : "******" + last4;
    }

    /** Phone -> {@code "******3210"}. */
    public static String phone(String phone) {
        String digits = digitsOnly(phone);
        if (digits.length() <= 4) {
            return stars(digits.length());
        }
        return stars(digits.length() - 4) + digits.substring(digits.length() - 4);
    }

    private static String digitsOnly(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    private static String stars(int count) {
        return "*".repeat(Math.max(0, count));
    }
}
