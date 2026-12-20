package com.finflow.credit.card.domain;

import com.finflow.credit.common.ApiException;

/** 4-digit PIN; rejects all-same digits and ascending/descending sequences. */
public final class PinPolicy {

    private PinPolicy() {
    }

    public static void validate(String pin) {
        if (pin == null || !pin.matches("^\\d{4}$")) {
            throw ApiException.badRequest("INVALID_PIN_FORMAT", "PIN must be exactly 4 digits");
        }
        if (isWeak(pin)) {
            throw ApiException.badRequest("WEAK_PIN", "PIN must not be repeated or sequential digits");
        }
    }

    public static boolean isWeak(String pin) {
        boolean allSame = pin.chars().distinct().count() == 1;
        boolean ascending = true;
        boolean descending = true;
        for (int i = 1; i < pin.length(); i++) {
            int diff = pin.charAt(i) - pin.charAt(i - 1);
            ascending &= diff == 1;
            descending &= diff == -1;
        }
        return allSame || ascending || descending;
    }
}
