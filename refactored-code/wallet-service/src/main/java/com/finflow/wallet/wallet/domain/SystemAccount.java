package com.finflow.wallet.wallet.domain;

/**
 * Platform accounts (one per currency). Normal side decides whether a DEBIT increases or decreases the balance.
 */
public enum SystemAccount {
    /** Receivable from the (simulated) card/UPI provider for captured top-ups. */
    TOPUP_CLEARING(Direction.DEBIT),
    /** Receivable from / payable to core-banking WALLET_SETTLEMENT GL. */
    BANK_SETTLEMENT(Direction.DEBIT),
    /** Owed to merchants for captured wallet payments (net of refunds). */
    MERCHANT_SETTLEMENT(Direction.CREDIT),
    /** Customer money held while an unload-to-bank saga is in flight. */
    PENDING_UNLOAD(Direction.CREDIT),
    /** Fee income (reserved; no fees are charged today). */
    FEES(Direction.CREDIT);

    private final Direction normalSide;

    SystemAccount(Direction normalSide) {
        this.normalSide = normalSide;
    }

    public Direction normalSide() {
        return normalSide;
    }
}
