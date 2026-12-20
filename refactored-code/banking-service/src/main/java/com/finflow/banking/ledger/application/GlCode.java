package com.finflow.banking.ledger.application;

/** Seeded general-ledger accounts (V2__seed_gl_accounts.sql). */
public enum GlCode {
    CASH_VAULT,
    EXTERNAL_CLEARING,
    WALLET_SETTLEMENT,
    CARD_SETTLEMENT,
    LOAN_DISBURSEMENT,
    LOAN_REPAYMENT,
    FEE_INCOME,
    INTEREST_EXPENSE
}
