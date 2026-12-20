# 07 — Transactional Outbox

## Why it matters

When a transfer posts, notification, wallet or credit must eventually learn about it. If the DB commit and the
Kafka publish are separate operations, one can succeed while the other fails — a **dual write**. In sagas that
means money stuck in limbo.

## Problem

```mermaid
flowchart LR
    A["commit DB tx"] --> B{"publish to Kafka"}
    B -->|ok| C["consistent"]
    B -->|"broker down or crash"| D["DB changed, event lost"]
    E["publish first"] --> F{"commit DB"}
    F -->|"rollback"| G["event for something that never happened"]
```

## Alternatives

| Option | Description |
|---|---|
| Publish in the transaction | Send to Kafka inside `@Transactional` |
| Kafka transactions + DB | Chained transaction managers (best-effort 1PC) |
| XA / 2PC | Distributed transaction across DB and broker |
| Transactional outbox + poller | Insert event row in same DB tx, relay publishes later |
| Outbox + CDC (Debezium) | Stream outbox table from binlog |
| Event sourcing | Event store is the source of truth |

## Trade-offs

| Option | Atomicity | Latency | Ops cost |
|---|---|---|---|
| Publish in tx | No (dual write) | Low | Low |
| Best-effort 1PC | Mostly; gaps on crash | Low | Low |
| XA | Yes | High, blocking | High, poor Kafka support |
| Outbox + poller | Yes (at-least-once) | Poll interval (≈ 0.5 s) | Low, polling load on DB |
| Outbox + CDC | Yes | Very low | Debezium/Kafka Connect to run |
| Event sourcing | Yes | Low | Paradigm shift |

## How FinFlow implements it

Every producing service has `outbox_events`:

| Column | Purpose |
|---|---|
| `id` (uuid) | becomes `eventId` in the envelope |
| `topic`, `message_key` | destination and partition key (aggregate id) |
| `event_type`, `aggregate_type`, `aggregate_id` | routing + ordering |
| `correlation_id` | tracing across the async hop |
| `payload` | full JSON envelope, no secrets/PAN |
| `status` | `PENDING` → `PUBLISHED` or `FAILED` |
| `attempts`, `last_error`, `next_attempt_at` | retry with backoff |
| `created_at`, `published_at` | ordering and lag metrics |

```mermaid
sequenceDiagram
    participant S as TransferService
    participant DB as MySQL
    participant R as OutboxRelay
    participant K as Kafka
    S->>DB: BEGIN, journal + postings + outbox_events PENDING, COMMIT
    loop every finflow.outbox.poll-ms = 500
        R->>DB: SELECT PENDING due ORDER BY created_at LIMIT 100 FOR UPDATE SKIP LOCKED
        R->>K: send topic, key, envelope, acks=all, idempotent producer
        alt ack
            R->>DB: PUBLISHED, published_at
        else error
            R->>DB: attempts++, next_attempt_at backoff, FAILED at max
        end
    end
```

- `OutboxWriter.append(topic, key, eventType, aggregate, payload)` is called inside the business transaction
  (propagation `MANDATORY` so it cannot be used outside one).
- `OutboxRelay` is a `@Scheduled` bean; `SKIP LOCKED` lets several instances run safely.
- Per-aggregate ordering: rows for an aggregate are published in `created_at` order with the same key.
- Monitoring: gauge of `PENDING` count and oldest age; `FAILED` rows alert and are replayable by admin.
- Housekeeping: `PUBLISHED` rows older than N days are purged.
- At-least-once: a crash after send but before marking `PUBLISHED` republishes → consumers dedupe (topic 08).

## Interview questions

1. **What problem does the outbox solve?**
   It makes "change state" and "announce the change" atomic by putting both in one local DB transaction, then
   delivering the announcement asynchronously with retries.

2. **What delivery guarantee does it give?**
   At-least-once. Duplicates are possible, so consumers must be idempotent.

3. **Polling vs CDC?**
   Polling is simple and portable but adds DB load and latency; CDC tails the binlog with lower latency but needs
   Debezium/Connect infrastructure. FinFlow chose polling for simplicity.

4. **How do you keep order?**
   Publish per aggregate in insertion order with the aggregate id as the Kafka key, and avoid parallel sends for
   the same key.

5. **What if the relay keeps failing?**
   Exponential backoff, mark `FAILED` after N attempts, alert, fix and replay. The business tx is already
   committed — never roll it back because of messaging.
