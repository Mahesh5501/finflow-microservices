package com.finflow.wallet.ledger;

/** Business meaning of one balanced journal. */
public enum JournalType {
    /** DR TOPUP_CLEARING / CR customer. */
    TOP_UP,
    /** DR sender / CR recipient. */
    P2P_TRANSFER,
    /** DR customer / CR MERCHANT_SETTLEMENT. */
    PAYMENT_CAPTURE,
    /** DR MERCHANT_SETTLEMENT / CR customer. */
    PAYMENT_REFUND,
    /** Legacy commerce charge via /withdrawals: DR customer / CR MERCHANT_SETTLEMENT. */
    LEGACY_WITHDRAWAL,
    /** Legacy commerce refund via /deposits: DR MERCHANT_SETTLEMENT / CR customer. */
    LEGACY_DEPOSIT,
    /** Saga load completed: DR BANK_SETTLEMENT / CR customer. */
    BANK_LOAD,
    /** Saga unload started: DR customer / CR PENDING_UNLOAD. */
    BANK_UNLOAD_HOLD,
    /** Saga unload completed: DR PENDING_UNLOAD / CR BANK_SETTLEMENT. */
    BANK_UNLOAD_SETTLE,
    /** Saga unload failed (compensation): DR PENDING_UNLOAD / CR customer. */
    BANK_UNLOAD_COMPENSATION
}
