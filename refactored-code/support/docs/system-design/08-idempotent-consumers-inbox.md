# 08 — Idempotent Consumers (Inbox Pattern)

## Why it matters

Kafka delivers at-least-once: rebalances, consumer crashes before offset commit and outbox republishes all cause
redelivery. If `banking.wallet-load.requested` is applied twice, the customer is debited twice.

## Problem

- Offsets are committed after processing; a crash in between replays the record.
- The outbox relay may publish the same event twice.
- Operators may replay from a DLT or reset offsets.

## Alternatives

| Option | Description |
|---|---|
| Inbox table (`processed_events`) | Record `eventId` in the same tx as the side effect |
| Natural idempotency | Business unique key (sagaId, requestId, merchant_reference) |
| Conditional state transitions | Only apply if aggregate is in expected state (`PENDING → COMPLETED`) |
| Kafka exactly-once (EOS) | Transactions read-process-write within Kafka |
| Redis "seen" set | Fast dedupe cache |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Inbox table | Atomic with DB side effect, generic | Table growth, needs purge |
| Natural key | No extra table | Not every event has one |
| State transitions | Domain-meaningful | Needs careful state machine |
| Kafka EOS | Exactly-once within Kafka | Does not cover external DB side effects |
| Redis set | Fast | Not atomic with DB → can skip or double-apply |

## How FinFlow implements it

`processed_events(event_id PK, consumer, processed_at)` in each consuming service.

```java
@KafkaListener(topics = "banking.commands", groupId = "core-banking")
@Transactional
public void on(EventEnvelope e) {
    if (!inboxGuard.firstTime(e.eventId(), "core-banking.commands")) {
        return;                       // duplicate: already applied
    }
    switch (e.eventType()) {
        case "banking.wallet-load.requested" -> walletSettlementHandler.load(e);
        default -> log.debug("ignoring {}", e.eventType()); // tolerant reader
    }
}
```

- `InboxGuard.firstTime` does `INSERT ... ` and catches the duplicate-key exception; because the insert and the
  journal share one transaction, "recorded but not applied" cannot happen.
- **Layered defence:** command handlers are also idempotent on the business id — core-banking looks up an
  existing journal with `reference = sagaId` and re-sends the same reply instead of posting again. This matters
  because wallet's `SagaTimeoutJob` re-publishes the *same sagaId* with a *new eventId*.
- **State guards:** wallet applies `banking.wallet-load.completed` only if the saga is still `PENDING`; a late or
  duplicate reply on a `COMPLETED` saga is a no-op.
- Offsets are committed after the transaction commits (record ack mode).
- Unknown `eventType` and unknown fields are ignored (topic 12).
- `processed_events` rows older than the max replay window (e.g. 30 days = DLT retention) are purged.

State diagram: see [LLD §1.2](../architecture/LLD.md#12-idempotent-consumer-inbox).

## Interview questions

1. **Why not dedupe in Redis?**
   The dedupe record and the side effect must commit atomically. Redis + MySQL is a dual write again.

2. **Event id or business id for dedupe?**
   Both. Event id catches redelivery of the same message; business id catches logically duplicate commands with
   new event ids (retries, timeouts, replays).

3. **Doesn't Kafka exactly-once solve this?**
   EOS covers consume-transform-produce within Kafka. Writing to MySQL is outside Kafka's transaction, so you
   still need an idempotent DB write.

4. **How do you handle out-of-order duplicates?**
   Use state machine guards (only `PENDING → COMPLETED`) and version numbers; ignore events that would move the
   aggregate backwards.

5. **How big does the inbox get?**
   One row per consumed event per consumer; purge beyond the replay horizon, or partition by date.
