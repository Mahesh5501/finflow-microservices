package com.finflow.identity.customer.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Customer lifecycle.
 *
 * <pre>
 * PENDING_KYC ──KYC approved──▶ ACTIVE ◀──▶ SUSPENDED
 *      │                          │            │
 *      └──────────▶ BLOCKED ◀─────┴────────────┘
 * any non-closed ──▶ CLOSED (terminal)
 * </pre>
 */
public enum CustomerStatus {
    PENDING_KYC,
    ACTIVE,
    SUSPENDED,
    BLOCKED,
    CLOSED;

    public Set<CustomerStatus> allowedTargets() {
        return switch (this) {
            case PENDING_KYC -> EnumSet.of(ACTIVE, BLOCKED, CLOSED);
            case ACTIVE -> EnumSet.of(SUSPENDED, BLOCKED, CLOSED);
            case SUSPENDED -> EnumSet.of(ACTIVE, BLOCKED, CLOSED);
            case BLOCKED -> EnumSet.of(ACTIVE, CLOSED);
            case CLOSED -> EnumSet.noneOf(CustomerStatus.class);
        };
    }

    public boolean canTransitionTo(CustomerStatus target) {
        return target != null && allowedTargets().contains(target);
    }

    /** Blocked/closed customers cannot log in or refresh sessions. */
    public boolean deniesLogin() {
        return this == BLOCKED || this == CLOSED;
    }
}
