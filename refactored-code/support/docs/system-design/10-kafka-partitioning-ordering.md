# 10 — Kafka Partitioning & Ordering

## Why it matters

"Account opened" must be processed before "transaction posted" for that account; "saga completed" must not be
overtaken by a stale "saga requested". Kafka only guarantees order **within a partition**, so the key choice is a
correctness decision, not just a performance one.

## Problem

- Random or null keys spread one aggregate's events across partitions → reordering.
- Too few partitions cap consumer parallelism; too many increase overhead and rebalance time.
- Producer retries without idempotence can reorder or duplicate messages.
- Hot keys (one merchant, one GL account) overload one partition.

## Alternatives

| Key strategy | Ordering | Distribution |
|---|---|---|
| No key (sticky/round-robin) | None | Even |
| Aggregate id (accountId, walletId) | Per aggregate | Good with many aggregates |
| Customer id | Per customer across aggregates | Skew for power users |
| Saga / request id | Per workflow | Even |
| Single partition | Total order | No parallelism |

## Trade-offs

- **Per-aggregate ordering** is almost always enough; global order is rarely needed and does not scale.
- Changing the partition count changes `hash(key) % n`, temporarily breaking ordering for in-flight keys —
  plan partition counts up front or migrate via a new topic.
- Consumer parallelism ≤ partition count per consumer group.
- `max.in.flight.requests.per.connection ≤ 5` with `enable.idempotence=true` preserves order on retries.

## How FinFlow implements it

| Topic | Key | Ordering guarantee |
|---|---|---|
| `identity.events` | `userId` | per customer lifecycle (registered → KYC → status) |
| `banking.events` | `accountId`, or `sagaId`/`requestId` for replies | per account; per saga reply |
| `banking.commands` | `sagaId` / `requestId` | per command |
| `credit.events` | `cardAccountId` / `loanId` | per card account / loan |
| `wallet.events` | `walletId` | per wallet |
| `commerce.events` | `orderId` | per order |

- `kafka-init` (`infrastructure/kafka/create-topics.sh`) creates each topic with **3 partitions** (compose) and a matching
  `.DLT` with the same partition count, so the dead-letter recoverer can keep the original partition.
- `KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`: a typo in a topic name fails loudly.
- Producer (outbox relay): `acks=all`, `enable.idempotence=true`, key = `outbox_events.message_key`.
- Consumer groups: one per service (`notification`, `core-banking`, `credit`, `wallet`, `commerce`); each
  service scales up to 3 consumers per topic in compose.
- Envelope carries `aggregateId` and `occurredAt`; consumers that care (credit, wallet) guard with state machine
  checks in case of cross-topic reordering (Kafka never orders across topics).

```mermaid
flowchart LR
    subgraph T["banking.events - 3 partitions"]
        P0["P0: ACC-1 opened, ACC-1 posted, ACC-1 posted"]
        P1["P1: ACC-2 opened, saga-9 load.completed"]
        P2["P2: ACC-3 posted"]
    end
    P0 --> C1["wallet consumer 1"]
    P1 --> C2["wallet consumer 2"]
    P2 --> C3["wallet consumer 3"]
```

Scaling plan: production would use ≥ 12 partitions, replication factor 3, `min.insync.replicas=2`.

## Interview questions

1. **How do you guarantee ordering for one account's events?**
   Use the account id as the key so all its events hash to one partition, publish them in commit order, and have a
   single consumer thread per partition.

2. **What happens to ordering when you add partitions?**
   Key-to-partition mapping changes, so new events for a key may land on a different partition than older unconsumed
   ones. Over-provision partitions or drain before resizing.

3. **How do you handle a hot key?**
   Split the aggregate (sub-accounts), add a salt for commutative events, or route to a dedicated topic. For GL
   accounts, key by the customer side instead.

4. **Does Kafka order across topics?**
   No. Cross-topic causality needs state checks, versions or a single topic per aggregate.

5. **What producer settings avoid reorder on retry?**
   `enable.idempotence=true`, `acks=all`, `max.in.flight.requests.per.connection ≤ 5`, retries > 0.
