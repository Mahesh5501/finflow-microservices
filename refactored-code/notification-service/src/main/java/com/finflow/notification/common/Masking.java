package com.finflow.notification.common;

/**
 * Log/display masking. Never log raw emails, phone numbers, PANs or account numbers.
 */
public final class Masking {

    private Masking() {
    }

    /** {@code john.doe@domain.com -> j***@d***.com}. */
    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return email;
        }
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        String domainName = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return local.charAt(0) + "***@" + domainName.charAt(0) + "***" + tld;
    }

    /** {@code +919876543210 -> ********3210}. */
    public static String phone(String phone) {
        if (phone == null || phone.isBlank()) {
            return phone;
        }
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() <= 4) {
            return "****";
        }
        return "*".repeat(digits.length() - 4) + digits.substring(digits.length() - 4);
    }

    /** Account number to last 4 only: {@code 501234567890 -> ****7890}. */
    public static String account(String accountNumber) {
        return "****" + last4(accountNumber);
    }

    /** {@code 4111111111111111 -> 411111******1111}. */
    public static String pan(String pan) {
        if (pan == null) {
            return null;
        }
        String digits = pan.replaceAll("[^0-9]", "");
        if (digits.length() < 10) {
            return "****" + last4(digits);
        }
        return digits.substring(0, 6) + "*".repeat(digits.length() - 10) + digits.substring(digits.length() - 4);
    }

    /** Last four alphanumeric characters (card last4 / account last4). */
    public static String last4(String value) {
        if (value == null) {
            return "****";
        }
        String clean = value.replaceAll("[^0-9A-Za-z]", "");
        if (clean.length() < 4) {
            return "****";
        }
        return clean.substring(clean.length() - 4);
    }
}
