package com.finflow.notification.notification.domain;

/**
 * Preference category. SECURITY and TRANSACTION alerts are mandatory and cannot be opted out of.
 */
public enum NotificationCategory {
    SECURITY(true),
    TRANSACTION(true),
    ACCOUNT(false),
    CARD(false),
    LOAN(false),
    WALLET(false),
    ORDER(false);

    private final boolean mandatory;

    NotificationCategory(boolean mandatory) {
        this.mandatory = mandatory;
    }

    public boolean isMandatory() {
        return mandatory;
    }
}
