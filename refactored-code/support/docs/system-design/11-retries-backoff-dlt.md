# 11 — Retries, Backoff & Dead-Letter Topics

## Why it matters

Transient failures (DB failover, broker leader election, SMTP hiccup) should heal themselves. Permanent failures
(malformed JSON, a bug) must not block a partition forever. In finance, you also must never *lose* a message —
it has to be parked somewhere visible.

## Problem

- Infinite retry on a poison message blocks every later message on that partition (head-of-line blocking).
- Immediate retries hammer a struggling dependency (retry storm).
- Dropping failed messages silently loses money-related events.
- Retrying non-idempotent operations duplicates side effects.

## Alternatives

| Option | Description |
|---|---|
| Blocking in-place retry | Retry the record on the consumer thread with backoff |
| Non-blocking retry topics | `topic-retry-1m`, `topic-retry-10m`, then DLT |
| Dead-letter topic (DLT) | Park after N attempts with error metadata |
| DB retry table | Persist failures, scheduler retries |
| Skip and log | Drop |

## Trade-offs

| Option | Ordering | Throughput | Complexity |
|---|---|---|---|
| Blocking retry | Preserved | Partition stalls during backoff | Low |
| Retry topics | Broken for that key | High | Medium |
| DLT | Broken for parked record | High | Low |
| DB retry table | App-defined | High | Medium |
| Skip | — | High | Unacceptable for money |

Backoff formula: `delay = min(cap, base × 2^attempt) ± jitter` — jitter avoids synchronized retry waves.

Classify errors:

| Retryable | Non-retryable |
|---|---|
| `TransientDataAccessException`, deadlock, timeout, 503 | Deserialization error, validation error, unknown required field, business rule violation |

## How FinFlow implements it

- Every consumer uses Spring Kafka `DefaultErrorHandler` with `ExponentialBackOffWithMaxRetries(3)`
  (e.g. 1 s → 2 s → 4 s), then `DeadLetterPublishingRecoverer` publishes to `<topic>.DLT`.
- Non-retryable exceptions (`DeserializationException`, `MethodArgumentNotValidException`, `IllegalArgumentException`
  from envelope validation) are registered with `addNotRetryableExceptions` → straight to DLT.
- DLT records keep the key and partition and add headers `kafka_dlt-exception-fqcn`,
  `kafka_dlt-exception-message`, `kafka_dlt-original-topic`, `-offset`, plus `X-Correlation-Id`.
- DLT topics: same partition count, **30-day retention** (vs 7 days on main topics) to give ops time.
- Retrying is safe because consumers are idempotent (topic 08).
- **Outbox relay retries** are separate: `attempts`, `next_attempt_at`, `FAILED` after max.
- **Notification channel retries** live in the `notifications` table (`attempts`, `next_attempt_at`,
  `RetryScheduler`), not in Kafka, so an SMTP outage never stalls partitions.
- **HTTP retries:** gateway retries only `GET` on 502/503/504 (2 retries, 50 → 200 ms). Commerce → wallet POSTs are
  retried only with the same `Idempotency-Key`.

```mermaid
flowchart LR
    A["record"] --> B["listener tx"]
    B -->|ok| C["commit offset"]
    B -->|"retryable error"| D["backoff 1s, 2s, 4s"]
    D --> B
    D -->|"exhausted"| E["topic.DLT"]
    B -->|"non-retryable"| E
    E --> F["alert + inspect + fix"]
    F --> G["replay to original topic"]
    G --> B
```

Replay: an admin tool re-publishes DLT records to the original topic; idempotent consumers make a replay of an
already-applied record harmless.

## Interview questions

1. **Why exponential backoff with jitter?**
   Exponential backoff gives a failing dependency time to recover; jitter spreads retries so clients don't retry in
   lockstep.

2. **Blocking retries vs retry topics?**
   Blocking keeps per-key ordering but stalls the partition; retry topics keep throughput but break ordering for
   the retried key. For ledger events FinFlow keeps ordering and uses short blocking retries.

3. **What goes to the DLT immediately?**
   Poison messages that will never succeed: bad JSON, schema violations, unknown required types.

4. **How do you safely replay a DLT?**
   Fix the cause, replay to the original topic, and rely on idempotent consumers; monitor replay progress.

5. **Can retries cause duplicates?**
   Yes — a retry after a partial success duplicates effects unless the operation is idempotent. That's why retries
   and idempotency are designed together.
