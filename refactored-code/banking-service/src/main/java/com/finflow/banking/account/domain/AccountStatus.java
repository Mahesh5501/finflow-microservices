package com.finflow.banking.account.domain;

/**
 * ACTIVE: all operations. FROZEN: credits only (debit freeze). SUSPENDED: no customer-initiated postings.
 * CLOSED: terminal, no postings. PENDING: reserved for accounts awaiting activation.
 */
public enum AccountStatus {
    PENDING,
    ACTIVE,
    SUSPENDED,
    FROZEN,
    CLOSED
}
