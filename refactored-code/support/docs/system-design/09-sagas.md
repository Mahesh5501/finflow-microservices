# 09 — Sagas (Choreography vs Orchestration, Compensation)

## Why it matters

Moving money between two ledgers owned by two services (bank account → wallet) cannot use one ACID transaction.
A saga splits it into local transactions with **compensating actions**, so the system ends either fully done or
fully undone — never half.

## Problem

- 2PC/XA across MySQL schemas and Kafka is slow, blocking and poorly supported.
- Without a saga, a failure after step 1 leaves money debited from the wallet but never credited to the bank.

## Alternatives

| Option | Description |
|---|---|
| 2PC / XA | Coordinator with prepare/commit phases |
| Choreography saga | Services react to each other's events; no central brain |
| Orchestration saga | One orchestrator sends commands and tracks state |
| Workflow engine | Temporal / Camunda style durable workflows |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| 2PC | Atomic | Blocking, coordinator SPOF, locks held across network |
| Choreography | Loose coupling, simple for 2–3 steps | Flow is implicit, hard to trace as steps grow, cyclic dependencies |
| Orchestration | Explicit state, easy timeouts/compensation, observable | Orchestrator is a hotspot; risk of anaemic participants |
| Workflow engine | Durable timers, retries, visibility | Extra infrastructure, learning curve |

Compensation rules:

- Compensations are **semantic** undo (a reversing journal), not a DB rollback.
- They must be idempotent and retryable; they can themselves fail and need retries.
- Pivot step: after it, the saga can only go forward. Put irreversible steps (external settlement) last.
- Isolation is lost: intermediate states are visible → use holds/pending states ("semantic locks").

## How FinFlow implements it

FinFlow uses **orchestration-lite**: the initiating service owns the saga state table and sends a *command* on
`banking.commands`; core-banking is a stateless participant replying on `banking.events`.

| Saga | Owner / state | Command → reply | Compensation |
|---|---|---|---|
| Bank → wallet load | wallet `bank_transfer_sagas` (LOAD) | `banking.wallet-load.requested` → `.completed/.failed` | None needed: wallet credits only after bank debit succeeds |
| Wallet → bank unload | wallet `bank_transfer_sagas` (UNLOAD) | `banking.wallet-unload.requested` → `.completed/.failed` | Release `PENDING_UNLOAD` hold back to wallet → `COMPENSATED` |
| Loan disbursement | credit `loans` | `banking.credit-disbursement.requested` → `.completed/.failed` | Loan stays `APPROVED`, retry or cancel |
| Card / loan payment | credit `card_payments`, `loan_repayments` | `banking.credit-debit.requested` → `.completed/.failed` | Mark payment `FAILED`; card/loan untouched |
| Commerce checkout | commerce `orders` | sync REST to wallet | Release stock, order `CANCELLED`; refund via `/internal/v1/refunds` |

Unload with compensation:

```mermaid
stateDiagram-v2
    [*] --> PENDING: hold journal wallet to PENDING_UNLOAD
    PENDING --> COMPLETED: unload.completed, PENDING_UNLOAD to BANK_SETTLEMENT
    PENDING --> COMPENSATED: unload.failed, PENDING_UNLOAD back to wallet
    PENDING --> PENDING: SagaTimeoutJob re-publish after 5 min
    COMPLETED --> [*]
    COMPENSATED --> [*]
```

- **Semantic lock:** the unload amount leaves the spendable wallet balance *before* the command is sent, so the
  customer cannot spend it twice while the saga is in flight.
- **Timeouts:** `SagaTimeoutJob` scans `status='PENDING' AND last_published_at < now - 5 min` (index
  `ix_bank_transfer_sagas_status_published`) and re-publishes with the same `sagaId`; core-banking is idempotent on
  `sagaId`, so a re-publish after success just re-sends the success reply.
- **No blind compensation on timeout:** the wallet never compensates an unload just because the bank was slow —
  the bank may have credited. It compensates only on an explicit `failed` reply; long-stuck sagas go to
  reconciliation (topic 20).

Full sequences: [LLD §6](../architecture/LLD.md#6-wallet-service).

## Interview questions

1. **Choreography or orchestration — which did FinFlow pick?**
   A light orchestration: the saga owner (wallet/credit) holds state and sends explicit commands; participants
   just reply. It keeps flows explicit without a separate orchestrator service.

2. **Why not compensate on timeout?**
   A timeout means "unknown", not "failed". Compensating could double-credit the customer if the bank already
   applied the command. Re-send idempotently and escalate instead.

3. **What is a pivot transaction?**
   The step after which the saga cannot be compensated and must complete — e.g., external settlement. Place it last.

4. **How do sagas handle isolation anomalies?**
   Semantic locks (holds, PENDING states), commutative updates, re-reading values, and versioned state checks.

5. **How do you observe a saga?**
   Saga table with status and timestamps, correlation id across all events, metrics on pending age, alerts on
   stuck sagas.
