package com.finflow.wallet.saga;

public enum SagaType {
    /** Bank account → wallet. */
    LOAD,
    /** Wallet → bank account (with compensation). */
    UNLOAD
}
