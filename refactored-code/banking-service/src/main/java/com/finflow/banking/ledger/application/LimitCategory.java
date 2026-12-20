package com.finflow.banking.ledger.application;

import com.finflow.banking.ledger.domain.JournalType;

import java.util.EnumSet;
import java.util.Set;

/** Daily limit bucket a debit counts against (per account, per Asia/Kolkata business day). */
public enum LimitCategory {
    WITHDRAWAL(EnumSet.of(JournalType.WITHDRAWAL)),
    TRANSFER(EnumSet.of(JournalType.INTERNAL_TRANSFER, JournalType.EXTERNAL_TRANSFER, JournalType.WALLET_LOAD)),
    NONE(EnumSet.noneOf(JournalType.class));

    private final Set<JournalType> journalTypes;

    LimitCategory(Set<JournalType> journalTypes) {
        this.journalTypes = journalTypes;
    }

    public Set<JournalType> journalTypes() {
        return journalTypes;
    }
}
