package com.finflow.wallet.saga;

/**
 * PENDING → COMPLETED (both types) | FAILED (LOAD only) | COMPENSATED (UNLOAD only; hold released back to wallet).
 */
public enum SagaStatus {
    PENDING,
    COMPLETED,
    FAILED,
    COMPENSATED;

    public boolean isTerminal() {
        return this != PENDING;
    }
}
