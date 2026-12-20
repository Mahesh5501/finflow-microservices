# 05 — Idempotency Keys

## Why it matters

Networks fail after the server commits but before the client sees the response. The client retries. Without
idempotency, a customer pays twice. Every money-moving API must make "retry" safe.

## Problem

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Server
    C->>S: POST transfer 500
    S->>S: debit and credit committed
    S--xC: response lost, timeout
    C->>S: POST transfer 500 retry
    S->>S: debits again - double transfer
```

## Alternatives

| Option | Description |
|---|---|
| Client-generated `Idempotency-Key` header | Server stores key + response, replays on retry |
| Natural business key | Unique constraint on e.g. `order_id`, `merchant_reference` |
| Server-issued token | Client first requests a token, then submits with it |
| Make operation naturally idempotent | `PUT` with full state, "set" instead of "add" |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Idempotency-Key | Generic, works for any POST, replays exact response | Storage, TTL, concurrency handling |
| Natural key | No extra table, DB-enforced | Only when a natural unique key exists |
| Server token | Strong control | Extra round-trip |
| Naturally idempotent | Simplest | Not possible for "move money" semantics |

Key design details:

- **Scope** the key by caller — two users can use the same UUID.
- **Fingerprint** the request — the same key with a different body is a client bug → reject, do not replay.
- **In-flight duplicates** — two concurrent requests with the same key: one wins the unique insert; the other
  gets `409 in progress` (or waits).
- **What to store** — the final status + body, so the replay is byte-identical.
- **TTL** — 24 h to 7 d; long enough for client retries.

## How FinFlow implements it

- Header `Idempotency-Key` (≤ 64 chars) **required** on all money-moving POSTs: transfers, deposits/withdrawals,
  wallet top-up/P2P/load/unload, card payments, loan repayments, commerce checkout, internal
  `/internal/v1/payments` and `/internal/v1/refunds`.
- Table `idempotency_keys(id, caller, idempotency_key, request_hash CHAR(64), response_status, response_body,
  created_at)` with `UNIQUE(caller, idempotency_key)` in every money service.
- `IdempotencyService` flow (see [LLD §1.3](../architecture/LLD.md#13-idempotency-key-algorithm-http)):

```mermaid
flowchart TD
    A["request + key"] --> B["hash = SHA-256 canonical body"]
    B --> C{"insert caller,key succeeds?"}
    C -->|yes| D["run business tx, store response, commit"]
    C -->|"no, exists"| E{"same hash?"}
    E -->|no| F["409 IDEMPOTENCY_KEY_REUSED"]
    E -->|yes| G{"response stored?"}
    G -->|yes| H["replay stored response"]
    G -->|no| I["409 request in progress"]
```

- The key row is written **in the same DB transaction** as the journal, so "key stored but no money moved"
  (or vice versa) is impossible.
- Defence in depth with natural keys: `wallet_payments.order_id UNIQUE`, `wallet_refunds (payment_id,
  refund_reference) UNIQUE`, `card_transactions.merchant_reference UNIQUE`, saga id as command id.
- Commerce derives deterministic downstream keys (`order-<orderId>`) so its own retries to wallet are safe.
- The gateway never retries POSTs (retry filter is GET-only).

## Interview questions

1. **Same key, different body — what do you return?**
   `409 IDEMPOTENCY_KEY_REUSED`. Replaying would hide a client bug; executing would break the idempotency promise.

2. **Where do you store the key — Redis or DB?**
   In the same relational DB and transaction as the business effect, so they commit atomically. Redis alone can
   lose the key or diverge from the ledger.

3. **Do you store failed responses?**
   Store deterministic outcomes (4xx business rejections). Don't store 5xx/transient failures — the tx rolls back,
   the key disappears, and the client may retry.

4. **How do you handle two concurrent requests with the same key?**
   The unique constraint serializes them: the loser sees an existing row without a response and gets a 409
   "in progress" (or polls).

5. **Is idempotency the same as exactly-once?**
   It gives exactly-once *effect* over at-least-once *delivery*; the request may arrive many times, the money
   moves once.
