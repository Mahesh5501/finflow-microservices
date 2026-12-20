package com.finflow.banking.ledger.application;

/** How strictly a debit is checked against the account's available balance. */
public enum FundsCheck {
    /** available after debit &gt;= minimum balance − overdraft limit (savings minimum / current overdraft). */
    STANDARD,
    /** available after debit &gt;= −overdraft limit (minimum balance waived, e.g. reversals). */
    OVERDRAFT_ONLY,
    /** No check (GL accounts, system postings). */
    NONE
}
