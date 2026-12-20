package com.finflow.banking.common;

/** Masks sensitive identifiers before they reach logs, events or non-owner responses. */
public final class Masking {

    private Masking() {
    }

    /** {@code 501234567890 -> ********7890}. */
    public static String account(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return accountNumber;
        }
        String trimmed = accountNumber.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "*".repeat(trimmed.length() - 4) + trimmed.substring(trimmed.length() - 4);
    }

    /** {@code 4111111111111111 -> 411111******1111}. */
    public static String pan(String pan) {
        if (pan == null) {
            return null;
        }
        String digits = pan.replaceAll("\\s", "");
        if (digits.length() < 13) {
            return "*".repeat(digits.length());
        }
        return digits.substring(0, 6) + "*".repeat(digits.length() - 10) + digits.substring(digits.length() - 4);
    }

    /** {@code john@domain.com -> j***@d***.com}. */
    public static String email(String email) {
        if (email == null || !email.contains("@")) {
            return email == null ? null : "***";
        }
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String domainName = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return firstChar(local) + "***@" + firstChar(domainName) + "***" + tld;
    }

    private static String firstChar(String value) {
        return value.isEmpty() ? "" : value.substring(0, 1);
    }
}
