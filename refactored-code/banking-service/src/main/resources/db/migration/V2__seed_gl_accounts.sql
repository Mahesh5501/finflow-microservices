-- General-ledger (system) accounts. Account numbers: prefix 90 + 9 digits + Luhn check digit (12 digits total).
-- normal_balance: DEBIT for assets/expenses (balance grows on debit), CREDIT for liabilities/income.

INSERT INTO accounts (account_number, customer_user_id, type, gl_code, normal_balance, currency, status,
                      ledger_balance, available_balance, minimum_balance, overdraft_limit,
                      daily_withdrawal_limit, daily_transfer_limit, version, created_at, updated_at)
VALUES
    ('900000000019', NULL, 'GL', 'CASH_VAULT',        'DEBIT',  'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000027', NULL, 'GL', 'EXTERNAL_CLEARING', 'CREDIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000035', NULL, 'GL', 'WALLET_SETTLEMENT', 'CREDIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000043', NULL, 'GL', 'CARD_SETTLEMENT',   'CREDIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000050', NULL, 'GL', 'LOAN_DISBURSEMENT', 'DEBIT',  'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000068', NULL, 'GL', 'LOAN_REPAYMENT',    'CREDIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000076', NULL, 'GL', 'FEE_INCOME',        'CREDIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('900000000084', NULL, 'GL', 'INTEREST_EXPENSE',  'DEBIT',  'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
