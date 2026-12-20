-- Sixteen cash-vault shards. Cash deposits, withdrawals and external settlements pick one shard
-- from a stable business key so concurrent money movement does not all lock CASH_VAULT.
-- The original CASH_VAULT row stays for balances posted before this migration.
-- Cash on the balance sheet is the sum of CASH_VAULT and CASH_VAULT_00 .. CASH_VAULT_15.

INSERT INTO accounts (account_number, customer_user_id, type, gl_code, normal_balance, currency, status,
                      ledger_balance, available_balance, minimum_balance, overdraft_limit,
                      daily_withdrawal_limit, daily_transfer_limit, version, created_at, updated_at)
VALUES
    ('910000000000', NULL, 'GL', 'CASH_VAULT_00', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000001', NULL, 'GL', 'CASH_VAULT_01', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000002', NULL, 'GL', 'CASH_VAULT_02', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000003', NULL, 'GL', 'CASH_VAULT_03', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000004', NULL, 'GL', 'CASH_VAULT_04', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000005', NULL, 'GL', 'CASH_VAULT_05', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000006', NULL, 'GL', 'CASH_VAULT_06', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000007', NULL, 'GL', 'CASH_VAULT_07', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000008', NULL, 'GL', 'CASH_VAULT_08', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000009', NULL, 'GL', 'CASH_VAULT_09', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000010', NULL, 'GL', 'CASH_VAULT_10', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000011', NULL, 'GL', 'CASH_VAULT_11', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000012', NULL, 'GL', 'CASH_VAULT_12', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000013', NULL, 'GL', 'CASH_VAULT_13', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000014', NULL, 'GL', 'CASH_VAULT_14', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('910000000015', NULL, 'GL', 'CASH_VAULT_15', 'DEBIT', 'INR', 'ACTIVE', 0, 0, 0, 0, 0, 0, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
