package com.finflow.wallet.wallet.domain;

import com.finflow.wallet.ledger.JournalType;

/**
 * Customer-facing label for one wallet posting (legacy {@code TransactionResponse.type}).
 */
public enum TransactionType {
    DEPOSIT,
    WITHDRAW,
    TOP_UP,
    SENT,
    RECEIVED,
    PAYMENT,
    REFUND,
    BANK_LOAD,
    BANK_UNLOAD,
    BANK_UNLOAD_REVERSAL;

    public static TransactionType from(JournalType journalType, Direction direction) {
        return switch (journalType) {
            case TOP_UP -> TOP_UP;
            case P2P_TRANSFER -> direction == Direction.DEBIT ? SENT : RECEIVED;
            case PAYMENT_CAPTURE -> PAYMENT;
            case PAYMENT_REFUND -> REFUND;
            case LEGACY_WITHDRAWAL -> WITHDRAW;
            case LEGACY_DEPOSIT -> DEPOSIT;
            case BANK_LOAD -> BANK_LOAD;
            case BANK_UNLOAD_HOLD, BANK_UNLOAD_SETTLE -> BANK_UNLOAD;
            case BANK_UNLOAD_COMPENSATION -> BANK_UNLOAD_REVERSAL;
        };
    }
}
