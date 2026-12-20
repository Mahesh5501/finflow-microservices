package com.finflow.banking.ledger.domain;

import java.util.EnumSet;
import java.util.Set;

public enum JournalType {
    DEPOSIT,
    WITHDRAWAL,
    INTERNAL_TRANSFER,
    EXTERNAL_TRANSFER,
    EXTERNAL_TRANSFER_SETTLEMENT,
    REVERSAL,
    WALLET_LOAD,
    WALLET_UNLOAD,
    CREDIT_DISBURSEMENT,
    CREDIT_DEBIT;

    /** Journal types that a bank employee may reverse manually; the rest are owned by rails/sagas. */
    public static final Set<JournalType> MANUALLY_REVERSIBLE = EnumSet.of(DEPOSIT, WITHDRAWAL, INTERNAL_TRANSFER);
}
