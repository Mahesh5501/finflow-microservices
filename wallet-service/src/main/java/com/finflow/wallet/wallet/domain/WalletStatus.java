package com.finflow.wallet.wallet.domain;

/**
 * Wallet lifecycle: ACTIVE (normal), FROZEN (debits blocked, credits allowed), CLOSED (terminal).
 */
public enum WalletStatus {
    ACTIVE,
    FROZEN,
    CLOSED
}
