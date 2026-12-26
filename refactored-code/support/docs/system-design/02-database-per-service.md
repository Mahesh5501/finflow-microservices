# 02 — Database per Service

## Why it matters

A shared database is the strongest coupling two services can have: a column rename in one breaks the other,
and any service can bypass another's invariants (for example updating a balance without a journal).
In banking, the ledger must have exactly **one writer**.

## Problem

- Cross-service joins make schema migrations a coordinated, multi-team release.
- Shared tables allow "just one quick UPDATE" that skips validation, audit and events.
- A slow query from one service degrades every other service on the same tables.

## Alternatives

| Option | Description |
|---|---|
| Shared database, shared schema | All services read/write all tables |
| Shared server, schema per service | One DB engine, isolated schemas and users |
| Database server per service | Full physical isolation |
| Polyglot persistence | Different DB technology per service |

## Trade-offs

| Option | Isolation | Cost / ops | Notes |
|---|---|---|---|
| Shared schema | None | Lowest | Easy joins, impossible independent evolution |
| Schema per service | Logical (grants) | Low | Noisy-neighbour risk remains; good for dev and small prod |
| Server per service | Physical | Higher | Independent scaling, backups, versions |
| Polyglot | Physical + tech fit | Highest | More skills and tooling needed |

Consequences of any per-service option:

- No cross-service foreign keys or joins → reference by opaque IDs.
- Queries spanning services need API composition, CQRS read models or a reporting warehouse.
- Cross-service consistency becomes eventual → outbox + sagas (topics 07, 09).

## How FinFlow implements it

```mermaid
flowchart LR
    subgraph mysql["MySQL 8.4 server"]
        I[("identity")]
        CB[("core_banking")]
        CR[("credit")]
        W[("wallet")]
        CO[("commerce")]
        N[("notification")]
    end
    ids["identity_svc"] --> I
    cbs["core_banking_svc"] --> CB
    crs["credit_svc"] --> CR
    ws["wallet_svc"] --> W
    cos["commerce_svc"] --> CO
    ns["notification_svc"] --> N
```

- `infrastructure/mysql/init/01-create-schemas.sh` creates one schema and one user per service and grants privileges
  **only** on that schema. A service physically cannot read another's tables.
- Each service owns its Flyway migrations in `src/main/resources/db/migration` and runs with
  `spring.jpa.hibernate.ddl-auto=validate`.
- Cross-service references are plain columns: `accounts.customer_user_id`, `bank_transfer_sagas.bank_account_id`,
  `wallet_payments.order_id`, `loans.disbursement_account_id` — no FKs.
- Read models replace joins: notification's `recipient_contacts` (from `identity.customer.registered`),
  core-banking's customer status projection (from `identity.customer.status-changed`).
- Moving to a server per service later needs only a new `DB_URL`; code is unchanged.

Every transactional service also carries its own infrastructure tables: `outbox_events`,
`processed_events`, `idempotency_keys`, `audit_log`.

## Interview questions

1. **How do you run a report that needs data from three services?**
   Not with a cross-DB join. Use API composition for small, online queries, or stream events (CDC/outbox) into
   a reporting store or warehouse for analytics.

2. **Is a shared MySQL server a violation of database-per-service?**
   No, if each service has its own schema and credentials with no cross grants. The principle is about
   ownership and encapsulation; physical separation is a scaling/availability decision.

3. **How do you keep referential integrity without foreign keys?**
   Validate at write time via API or local projection, make references immutable IDs, handle "not found"
   gracefully, and reconcile periodically.

4. **What about transactions spanning two services?**
   Avoid them by boundary design; where unavoidable use a saga with compensations, not 2PC/XA.

5. **How does this affect testing?**
   Each service tests against its own schema with Testcontainers; contract tests cover the seams.
