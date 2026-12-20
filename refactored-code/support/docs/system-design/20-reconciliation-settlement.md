# 20 — Reconciliation & Settlement

## Why it matters

Distributed systems and external rails **will** disagree sometimes: a reply lost, a rail reports late, a bug
posts once on one side. Reconciliation is the safety net that detects every disagreement and drives it to
resolution. In real banks it is a daily, audited process; a break left unexplained is an incident.

## Problem

- Core-banking GL `WALLET_SETTLEMENT` says ₹10,00,000 moved to wallets; wallet's `BANK_SETTLEMENT` says ₹9,99,500.
- An external transfer is `PENDING` in FinFlow but the (simulated) rail settled it.
- A saga stuck in `PENDING` for hours with money on hold.

## Alternatives

| Approach | Description |
|---|---|
| Real-time matching | Match each event as it arrives (streaming) |
| Batch reconciliation | Daily/periodic comparison of totals and line items |
| Two-way match | Internal ledger vs counterparty file, by reference |
| Three-way match | Ledger vs counterparty vs bank statement/nostro |
| Control totals only | Compare sums and counts, drill down on mismatch |

## Trade-offs

| Approach | Detection latency | Cost | Precision |
|---|---|---|---|
| Real-time | Seconds | High (stateful stream) | Line-level |
| Batch | Hours | Low | Line-level |
| Control totals | Hours | Very low | Aggregate; needs drill-down |
| Three-way | Hours–days | Higher | Strongest |

Break classification: **timing** (will self-resolve, e.g. in-flight saga), **missing** (one side absent),
**amount mismatch**, **duplicate**. Each needs an owner, age SLA and resolution action (adjusting journal,
replay, manual review).

## How FinFlow implements it

**Settlement (simulated rail).** External transfers post `DEBIT customer / CREDIT EXTERNAL_CLEARING` and create
`external_transfers` (`PENDING`, `settle_after`). `ExternalSettlementScheduler` (every 30 s, `SKIP LOCKED`):

- `SETTLED` → `DEBIT EXTERNAL_CLEARING / CREDIT CASH_VAULT` (nostro settlement).
- `FAILED` → reversing journal `DEBIT EXTERNAL_CLEARING / CREDIT customer`, original `REVERSED`, event
  `banking.transaction.reversed`.
- Invariant: `EXTERNAL_CLEARING` balance = Σ amounts of `PENDING` external transfers.

**Cross-ledger reconciliation jobs (design):**

| Check | Left side | Right side | Expected |
|---|---|---|---|
| Wallet settlement | core-banking GL `WALLET_SETTLEMENT` net movement | wallet `BANK_SETTLEMENT` net movement | equal, allowing in-flight sagas |
| Saga-level | core-banking journals with `reference = sagaId` | wallet `bank_transfer_sagas` by id | one-to-one, statuses consistent |
| Card settlement | GL `CARD_SETTLEMENT` | credit `card_payments` COMPLETED | equal |
| Loans | GL `LOAN_DISBURSEMENT` / `LOAN_REPAYMENT` | credit `loans`, `loan_repayments` | equal |
| Ledger integrity | Σ debits per journal | Σ credits per journal | zero difference |
| Cached balance | `accounts.ledger_balance` | last `ledger_postings.balance_after` | equal |
| Commerce | `orders` PAID total | wallet `wallet_payments` CAPTURED | equal per order_id |

```mermaid
flowchart LR
    A["extract core-banking GL movements by reference"] --> M{"match on sagaId / requestId / orderId"}
    B["extract wallet / credit / commerce records"] --> M
    M -->|matched| OK["reconciled"]
    M -->|"in flight under SLA"| T["timing break, recheck next run"]
    M -->|"missing or mismatch"| X["break record + alert"]
    X --> R["resolve: replay command, adjusting journal, manual review"]
```

- Joins happen by **reference IDs carried in events** (`sagaId`, `requestId`, `order_id`), never by cross-DB SQL —
  extracts come from each service's internal/admin API or from the event stream.
- Stuck sagas (`PENDING` beyond SLA even after `SagaTimeoutJob` re-publishes) are surfaced as breaks, not
  auto-compensated.
- Fixes are always **new journals** with a reason and audit record; history is never edited.

## Interview questions

1. **What is the difference between clearing and settlement?**
   Clearing is exchanging and confirming transaction details and obligations; settlement is the actual transfer of
   funds between institutions. FinFlow's `EXTERNAL_CLEARING` holds funds between the two.

2. **How do you reconcile two microservices' ledgers without a shared DB?**
   Extract both sides (events or APIs), match by shared business reference, compare amounts and statuses, and
   classify breaks.

3. **A saga is PENDING for 2 hours — what do you do?**
   Check whether core-banking has a journal for the sagaId. If yes, re-send its reply; if no, re-send the command.
   Compensate only on a definitive failure.

4. **How do you fix a confirmed break?**
   Post an adjusting or reversing journal with a documented reason, approval and audit trail.

5. **Why is reconciliation needed if you have outbox and idempotency?**
   Those reduce failures; they don't prove correctness. Bugs, manual operations and external parties still cause
   divergence — reconciliation detects it.
