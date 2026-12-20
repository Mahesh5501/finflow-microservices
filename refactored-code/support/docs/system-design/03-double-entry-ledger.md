# 03 — Double-Entry Ledger

## Why it matters

A single `balance` column tells you *what* the balance is, never *why*. Double-entry bookkeeping records every
movement as equal debits and credits across accounts, so money is never created or destroyed by a bug, and every
balance can be rebuilt and audited from history.

## Problem

- `UPDATE accounts SET balance = balance - 100` with no history cannot be audited or reconciled.
- A crash between debiting A and crediting B loses money if the two updates are not tied together.
- Corrections by editing rows destroy the audit trail.

## Alternatives

| Option | Description |
|---|---|
| Balance column only | Mutable balance, maybe a loose transaction log |
| Single-entry transaction log | One row per transaction with signed amount |
| Double-entry journal + postings | Journal header, ≥ 2 postings, Σdebits = Σcredits |
| Event-sourced ledger | Balances are projections of an append-only event stream |

## Trade-offs

| Option | Auditability | Complexity | Read speed |
|---|---|---|---|
| Balance only | Poor | Trivial | Fast |
| Single-entry | Medium, no counter-side | Low | Needs aggregation or cached balance |
| Double-entry | Strong, self-checking | Medium | Cached balance + `balance_after` |
| Event-sourced | Strongest | High (snapshots, replay) | Projection-dependent |

FinFlow uses double-entry **plus** a cached balance on `accounts`, updated in the same transaction. The cache is
verifiable: `balance = Σcredits − Σdebits` for credit-normal accounts.

## How FinFlow implements it

```mermaid
erDiagram
    JOURNAL_ENTRIES ||--|{ LEDGER_POSTINGS : contains
    ACCOUNTS ||--o{ LEDGER_POSTINGS : affects
    JOURNAL_ENTRIES {
        varchar id PK
        varchar type
        varchar status
        varchar reversal_of
    }
    LEDGER_POSTINGS {
        varchar journal_id FK
        bigint account_id FK
        varchar direction
        decimal amount
        decimal balance_after
    }
    ACCOUNTS {
        bigint id PK
        varchar type
        varchar gl_code
        decimal ledger_balance
        decimal available_balance
    }
```

Core-banking (`JournalService.post(JournalRequest)`):

1. Lock involved `accounts` rows `FOR UPDATE` in ascending id order.
2. Build postings; assert every `amount > 0` and `Σ DEBIT == Σ CREDIT` (`compareTo`, not `equals`).
3. Insert `journal_entries` (status `POSTED`) and `ledger_postings` with `balance_after`.
4. Update cached balances; insert `outbox_events`; commit.

Posting examples (customer deposit accounts are **credit-normal liabilities**):

| Business event | Debit | Credit |
|---|---|---|
| Cash deposit | GL `CASH_VAULT` | customer account |
| Withdrawal | customer account | GL `CASH_VAULT` |
| Internal transfer | source customer | target customer |
| External transfer | customer | GL `EXTERNAL_CLEARING` |
| Wallet load | customer | GL `WALLET_SETTLEMENT` |
| Card payment | customer | GL `CARD_SETTLEMENT` |
| Loan disbursement | GL `LOAN_DISBURSEMENT` | customer |

- **Immutability:** postings are append-only. A mistake is fixed by a *reversing journal* (`reversal_of` =
  original id, swapped directions); the original becomes `REVERSED`.
- **Wallet ledger** mirrors the model: `wallet_journal`, `wallet_postings` (`CHECK amount > 0`), accounts with
  `normal_side` and `allow_negative` (system accounts such as `BANK_SETTLEMENT` may go negative).
- **Credit** uses a typed sub-ledger `card_transactions` (PURCHASE, PAYMENT, INTEREST, LATE_FEE, ...).
- Nightly check: `SELECT journal_id FROM ledger_postings GROUP BY journal_id HAVING SUM(CASE direction ...) <> 0`
  must return nothing; trial balance across all accounts must be zero.

## Interview questions

1. **Why store `balance_after` on each posting?**
   Statements and point-in-time balances become O(1) lookups, and drift between the cached balance and postings
   is easy to detect.

2. **How do you correct a wrong posting?**
   Never update or delete. Post a reversing journal referencing the original, then post the correct one.

3. **Where does money "come from" on a deposit?**
   From a GL account (`CASH_VAULT`). Every movement has a counter-side, so the system always sums to zero.

4. **Where is the balance invariant enforced — DB or code?**
   In code before commit (MySQL lacks deferred cross-row constraints), backed by per-row CHECKs (`amount > 0`) and
   a reconciliation job that would flag any violation.

5. **Debit/credit normal side?**
   Assets/expenses increase with debits; liabilities/income increase with credits. A bank's customer deposit is
   a liability, so a credit increases it.
