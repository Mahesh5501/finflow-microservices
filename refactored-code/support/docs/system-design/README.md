# FinFlow System Design Guide — Fintech Engineering Interview Companion

This guide explains the design decisions behind FinFlow as a set of focused, interview-ready topics.
Each topic follows the same structure:

1. **Why it matters** — the business or risk reason.
2. **Problem** — what goes wrong without it.
3. **Alternatives** — the realistic options.
4. **Trade-offs** — what each option costs.
5. **How FinFlow implements it** — verify concrete classes, tables and topics against the
   [current architecture](../ARCHITECTURE.md), service docs and source. The
   [platform design reference](../architecture/PLATFORM_DESIGN_REFERENCE.md) describes target/learning design.
6. **Interview questions** — 3–5 questions with crisp answers.

Companion documents: [HLD](../architecture/HLD.md) · [LLD](../architecture/LLD.md) ·
[Platform design reference](../architecture/PLATFORM_DESIGN_REFERENCE.md).

> FinFlow simulates rails, card networks, bureaus and KYC vendors. Nothing in this guide claims
> PCI DSS or banking regulatory compliance — see [topic 27](27-regulatory-considerations.md).

## Topics

### Architecture and data

| # | Topic | One-line takeaway |
|---|---|---|
| 01 | [Microservice boundaries & DDD](01-microservice-boundaries-ddd.md) | Split by consistency boundary, not by noun |
| 02 | [Database per service](02-database-per-service.md) | One schema + one DB user per service; integrate through APIs and events |
| 03 | [Double-entry ledger](03-double-entry-ledger.md) | Every journal balances; postings are immutable |
| 04 | [Money representation](04-money-representation.md) | `BigDecimal`, `DECIMAL(19,4)`, `HALF_EVEN`, explicit currency |
| 05 | [Idempotency keys](05-idempotency-keys.md) | Same key + same body replays; different body → 409 |
| 06 | [Concurrency control](06-concurrency-control.md) | Pessimistic lock balances in ascending id order; optimistic for aggregates |

### Messaging and distributed workflows

| # | Topic | One-line takeaway |
|---|---|---|
| 07 | [Transactional outbox](07-transactional-outbox.md) | No dual writes: business row + outbox row in one tx |
| 08 | [Idempotent consumers / inbox](08-idempotent-consumers-inbox.md) | `processed_events` in the same tx as the side effect |
| 09 | [Sagas](09-sagas.md) | Local transactions + compensations instead of 2PC |
| 10 | [Kafka partitioning & ordering](10-kafka-partitioning-ordering.md) | Key by aggregate id for per-aggregate ordering |
| 11 | [Retries, backoff & DLT](11-retries-backoff-dlt.md) | Bounded exponential retries, then park in `<topic>.DLT` |
| 12 | [Event versioning & schema evolution](12-event-versioning-schema-evolution.md) | Additive changes; `version` field; tolerant readers |

### Edge, security and APIs

| # | Topic | One-line takeaway |
|---|---|---|
| 13 | [Distributed tracing & correlation IDs](13-distributed-tracing-correlation-ids.md) | One ID across REST, Kafka, logs |
| 14 | [API gateway patterns](14-api-gateway-patterns.md) | Edge concerns centralised, business logic never |
| 15 | [Rate limiting algorithms](15-rate-limiting-algorithms.md) | Redis token bucket per user or IP |
| 16 | [JWT, refresh rotation & JWKS](16-jwt-refresh-rotation-jwks.md) | Short RS256 access token, rotating opaque refresh token |
| 17 | [RBAC & ownership authorization](17-rbac-ownership-authorization.md) | Permission gates the endpoint; ownership gates the row |
| 18 | [PII/PCI masking & tokenization](18-pii-pci-masking-tokenization.md) | Never store CVV; PAN as last4 + HMAC token |
| 19 | [Cursor vs offset pagination](19-cursor-vs-offset-pagination.md) | Keyset cursors for stable, fast ledgers |

### Financial domain

| # | Topic | One-line takeaway |
|---|---|---|
| 20 | [Reconciliation & settlement](20-reconciliation-settlement.md) | Trust but verify: compare ledgers, clearing and sagas |
| 21 | [Credit card billing math](21-credit-card-billing-math.md) | Total due, min due, interest, late fee |
| 22 | [Loan EMI & amortization](22-loan-emi-amortization.md) | EMI formula with `DECIMAL128`, last-installment adjustment |

### Operations and quality

| # | Topic | One-line takeaway |
|---|---|---|
| 23 | [Resilience patterns](23-resilience-patterns.md) | Timeouts first, then circuit breakers and bulkheads |
| 24 | [Observability](24-observability-red-use.md) | RED for services, USE for resources, alerts on symptoms |
| 25 | [Testing strategy](25-testing-strategy.md) | Unit → slice → Testcontainers → contract → scenario/chaos |
| 26 | [Deployment & scaling](26-deployment-and-scaling.md) | Compose → Kubernetes, HPA, expand/contract migrations |
| 27 | [Regulatory considerations](27-regulatory-considerations.md) | What is simulated and what is NOT covered |

## Suggested study paths

- **Payments backend interview (60 min prep):** 03 → 05 → 06 → 07 → 08 → 09 → 20.
- **Security interview:** 14 → 15 → 16 → 17 → 18 → 27.
- **Platform / SRE interview:** 10 → 11 → 13 → 23 → 24 → 26.
- **Lending / cards domain:** 04 → 21 → 22 → 20.
