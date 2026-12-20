# 06 — Concurrency Control (Pessimistic vs Optimistic, Deadlock Ordering)

## Why it matters

Two withdrawals of ₹800 against a ₹1,000 balance, arriving at the same millisecond, must not both succeed.
Lost updates and write skew on balances are direct financial losses.

## Problem

```mermaid
sequenceDiagram
    participant T1 as Tx 1 withdraw 800
    participant DB as accounts row balance 1000
    participant T2 as Tx 2 withdraw 800
    T1->>DB: SELECT balance = 1000
    T2->>DB: SELECT balance = 1000
    T1->>DB: UPDATE balance = 200
    T2->>DB: UPDATE balance = 200
    Note over DB: 1600 paid out, balance shows 200 - lost update
```

Plus deadlocks: Tx A locks account 1 then 2; Tx B locks 2 then 1 → both wait forever until MySQL kills one
(error 1213).

## Alternatives

| Option | Mechanism |
|---|---|
| Pessimistic locking | `SELECT ... FOR UPDATE` row locks held until commit |
| Optimistic locking | `@Version` column; `UPDATE ... WHERE version = ?`; retry on conflict |
| Atomic conditional update | `UPDATE accounts SET bal = bal - ? WHERE id = ? AND bal >= ?` |
| SERIALIZABLE isolation | DB detects conflicts |
| Single-writer per account | Route all commands for an account to one thread/partition |

## Trade-offs

| Option | Best for | Cost |
|---|---|---|
| Pessimistic | Hot rows, high contention, must-not-fail money ops | Lock waits, deadlock risk, lower throughput |
| Optimistic | Low contention aggregates (profile, order, card status) | Retries under contention, wasted work |
| Conditional update | Single-row balance checks | Hard to extend to multi-row invariants + postings |
| SERIALIZABLE | Correctness by default | Heavy locking in MySQL (gap locks), poor throughput |
| Single writer | Very high throughput ledgers | Architectural complexity (actor/partition model) |

## How FinFlow implements it

- **MySQL runs READ-COMMITTED** (`--transaction-isolation=READ-COMMITTED` in compose): fewer gap locks; explicit
  locks where correctness needs them.
- **Balance mutation = pessimistic.** Core-banking `BalanceLocker.lockInOrder(ids)`:

```sql
SELECT * FROM accounts WHERE id IN (:ids) ORDER BY id FOR UPDATE;
```

  Locks are always taken in **ascending id order**, whatever the transfer direction, so A→B and B→A cannot form
  a cycle. The same rule applies to wallet (`WalletLedger`) and credit (`card_accounts` for authorizations/payments).
- **Aggregates = optimistic.** `@Version` on `accounts`, `wallet_accounts`, `wallet_payments`,
  `bank_transfer_sagas`, `card_accounts`, `loans`, `orders`, `products` (stock). Conflicts surface as
  `ObjectOptimisticLockingFailureException` → 409 `CONCURRENT_MODIFICATION` or a bounded retry.
- **Deadlock retry:** a `@Retryable`-style wrapper re-runs the *whole* transaction on MySQL 1213/1205, up to 3
  times with jitter. Idempotency keys make the retry safe.
- **Short transactions:** no remote calls inside a locked transaction (commerce calls wallet *after* reserving
  stock in its own tx; Kafka publish happens via outbox, after commit).
- **Workers:** outbox relay and settlement schedulers use `FOR UPDATE SKIP LOCKED` so multiple instances split
  work without blocking each other.
- **Holds:** `available = ledger − active holds`; holds are created under the same account lock.

## Interview questions

1. **When do you pick pessimistic over optimistic?**
   When contention is high and failure/retry is expensive or user-visible — balances. Optimistic fits rarely
   conflicting aggregates where a retry is cheap.

2. **How do you prevent deadlocks in transfers?**
   Acquire locks in a global deterministic order (ascending account id), keep transactions short, and retry on
   deadlock detection as a safety net.

3. **Why not just `UPDATE ... WHERE balance >= amount`?**
   Works for one row, but a transfer needs two rows, postings, limits and outbox rows consistent together; explicit
   locks make the multi-row invariant straightforward.

4. **What does `SKIP LOCKED` give you?**
   Queue-like parallelism: each worker claims different rows instead of waiting on rows another worker holds.

5. **How would you test this?**
   Concurrency tests firing N parallel withdrawals (ExecutorService + CountDownLatch) against MySQL Testcontainers;
   assert exactly floor(balance/amount) succeed and the ledger reconciles.
