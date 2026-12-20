# 23 — Resilience (Circuit Breaker, Timeouts, Bulkheads)

## Why it matters

In a microservice platform, the slowest dependency sets the failure mode for everyone. A hung wallet-service must
not exhaust commerce's threads, then the gateway's connections, then take down login. Resilience patterns contain
failures so the rest of the bank keeps working.

## Problem

- No timeout → threads wait forever → pool exhaustion → cascading outage.
- Retrying a dependency that is down multiplies load (retry storm).
- One noisy feature consumes the shared thread/connection pool.

## Alternatives

| Pattern | What it does |
|---|---|
| Timeouts | Bound every remote call (connect + response) |
| Retries with backoff | Recover from transient errors (idempotent ops only) |
| Circuit breaker | Stop calling a failing dependency; probe later |
| Bulkhead | Separate pools/semaphores per dependency |
| Rate limiter / load shedding | Reject excess load early |
| Fallback | Degraded response (cached data, "pending") |
| Async decoupling | Queue work so callers don't depend on availability |

## Trade-offs

| Pattern | Benefit | Cost / risk |
|---|---|---|
| Timeouts | Frees resources | Too short = false failures; "unknown outcome" for writes |
| Retries | Masks blips | Amplifies load; duplicates non-idempotent writes |
| Circuit breaker | Fast failure, recovery time for dependency | Tuning; may trip on noisy metrics |
| Bulkhead | Isolation | Under-utilised capacity |
| Fallback | Availability | Stale or partial data; never fake a money result |
| Async | Availability, smoothing | Eventual consistency |

Order of priority: **timeouts first** (everything else relies on them), then breakers/bulkheads, then retries.

## How FinFlow implements it

Gateway (`application.yml`):

| Setting | Value |
|---|---|
| HTTP client | `connect-timeout` and `response-timeout` from `app.http.*` |
| Resilience4j circuit breaker (per route: `identityCb`, `coreBankingCb`, `creditCb`, `walletCb`, `commerceCb`, `notificationCb`) | sliding window 20, failure threshold 50 %, open 10 s, 5 half-open calls, auto transition |
| Time limiter | 5 s |
| Fallback | `forward:/fallback/<service>` → 503 problem+json |
| Retry | GET only, 502/503/504, 2 retries, 50–200 ms |

```mermaid
stateDiagram-v2
    [*] --> CLOSED
    CLOSED --> OPEN: failure rate >= 50 percent over 20 calls
    OPEN --> HALF_OPEN: after 10 s
    HALF_OPEN --> CLOSED: 5 trial calls succeed
    HALF_OPEN --> OPEN: trial calls fail
```

Services:

- **Commerce → wallet** (`WalletClient`): connect/read timeouts, circuit breaker, bulkhead semaphore. On timeout the
  order stays `PENDING_PAYMENT` (outcome unknown) and is resolved by retrying with the same idempotency key or by
  consuming `wallet.payment.captured` — never by assuming failure.
- **Async by design:** bank↔wallet and credit↔bank money movement use Kafka commands, so core-banking downtime
  delays sagas rather than failing them.
- **Kafka consumers:** bounded retries then DLT (topic 11); notification sends email after commit so SMTP outages
  don't block partitions.
- **DB:** HikariCP pool sizes per service, `connectionTimeout`, and short transactions (no remote calls under locks).
- **Containers:** memory limits (768 MB), `-XX:+ExitOnOutOfMemoryError` so the orchestrator restarts a broken JVM,
  health checks gate dependency startup.
- **Alerting:** `CircuitBreakerOpen` Prometheus alert.

## Interview questions

1. **Why are timeouts the most important pattern?**
   Without them, breakers never see failures quickly and resources stay blocked; every other pattern assumes
   bounded waits.

2. **What does a timeout mean for a payment POST?**
   Unknown outcome. Don't report failure or retry blindly; query status or retry with the same idempotency key.

3. **How should circuit breaker thresholds be chosen?**
   From observed error rates and latency under normal load; use a minimum number of calls and a sliding window so a
   few errors at low traffic don't trip it.

4. **What is a bulkhead?**
   Isolating resources (thread pools, connection pools, semaphores) per dependency so one failing dependency can't
   consume everything.

5. **Can a fallback return a fake success?**
   Never for money. Fallbacks can return cached reads or an explicit "pending/unavailable" state.
