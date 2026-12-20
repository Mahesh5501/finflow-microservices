package com.finflow.identity.customer.domain;

import java.util.regex.Pattern;

/**
 * Supported identity documents with a format check on the normalized (upper-case, no spaces/hyphens)
 * number. Format checks only — there is no real e-KYC vendor behind this (simulated).
 */
public enum KycDocumentType {
    PAN("[A-Z]{5}[0-9]{4}[A-Z]"),
    AADHAAR("[2-9][0-9]{11}"),
    PASSPORT("[A-Z][0-9]{7}"),
    DRIVING_LICENCE("[A-Z]{2}[0-9]{2}[0-9A-Z]{7,16}");

    private final Pattern pattern;

    KycDocumentType(String regex) {
        this.pattern = Pattern.compile(regex);
    }

    public boolean isValidNumber(String normalizedNumber) {
        return normalizedNumber != null && pattern.matcher(normalizedNumber).matches();
    }
}
