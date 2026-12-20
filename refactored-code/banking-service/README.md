# banking-service

FinFlow's system of record for money. It owns customer accounts (SAVINGS, CURRENT), the internal GL accounts, and a
**double-entry ledger**. Every balance change is a balanced journal, so the books always add up.

| | |
|---|---|
| Port | `18085` |
| Database | MySQL schema `account` (user `account_svc`), migrated by Flyway |
| Kafka | produces `banking.events`; consumes `banking.commands` and `identity.events` |
| Auth | RS256 access JWTs verified via identity-service JWKS; `X-Internal-Token` for `/internal/**` |
| Package | `com.finflow.banking` |

> **Simulation disclaimer.** FinFlow is a demo platform. Customer self-service deposits and external transfers
> (NEFT/IMPS-style) are **simulated**: no real rail is called and no real money moves. Responses carry
> `simulated: true` and journals use the channels `SELF_SERVICE_SIMULATED` or `EXTERNAL_RAIL_SIMULATED`.

---

## 1. Ledger model

* Every account has a **normal balance** side.
  * Customer accounts are CREDIT-normal, because the bank owes the customer.
  * `CASH_VAULT`, `LOAN_DISBURSEMENT` and `INTEREST_EXPENSE` are DEBIT-normal.
  * `EXTERNAL_CLEARING`, `WALLET_SETTLEMENT`, `CARD_SETTLEMENT`, `LOAN_REPAYMENT` and `FEE_INCOME` are CREDIT-normal.
* A **journal** (`journal_entries`) is one business transaction. It holds 2..n **postings** (`ledger_postings`).
* For each journal, Σ debits = Σ credits. Postings are immutable.
* Errors are corrected by a **reversing journal**, never by editing a posting. The original is marked `REVERSED` and
  linked through `reversal_of` and `reversed_by`.
* `accounts.ledger_balance` is the running balance in the account's normal direction.
* `available_balance` is `ledger_balance − active holds`.
* Each posting stores `balance_after`, so statements never need to re-aggregate.
* Global invariant: Σ balances of DEBIT-normal accounts = Σ balances of CREDIT-normal accounts.
* Amounts are `DECIMAL(19,4)` and `BigDecimal` with scale 4 and `HALF_EVEN` rounding. There are no floating-point types.

| Operation | Debit | Credit |
|---|---|---|
| Deposit (branch cash / simulated self-service) | CASH_VAULT | customer |
| Withdrawal | customer | CASH_VAULT |
| Internal transfer | sender | receiver |
| External transfer, initiation | customer | EXTERNAL_CLEARING |
| External transfer, settlement (simulated rail) | EXTERNAL_CLEARING | CASH_VAULT |
| External transfer, failure | reversal of the initiation journal | |
| Wallet load (saga) | customer | WALLET_SETTLEMENT |
| Wallet unload (saga) | WALLET_SETTLEMENT | customer |
| Credit disbursement (saga) | LOAN_DISBURSEMENT | customer |
| Credit debit: loan repayment / card payment (saga) | customer | LOAN_REPAYMENT / CARD_SETTLEMENT |

### Business rules

* **Account numbers.** 12 digits: a type prefix (`50` savings, `60` current, `90` GL), 9 random digits, and a Luhn check digit.
* **Funds check on customer debits.**
  * SAVINGS: `available − amount ≥ minimumBalance` (default 1000).
  * CURRENT: `available − amount ≥ −overdraftLimit` (default 0).
* **Daily limits.** Computed per Asia/Kolkata business day from the sum of POSTED debits.
  * `WITHDRAWAL` counts withdrawals.
  * `TRANSFER` counts internal transfers, external transfers and wallet loads.
  * Defaults: savings 50 000 / 200 000; current 200 000 / 1 000 000.
* **Account status.**
  * `ACTIVE` allows all postings.
  * `FROZEN` allows credits only.
  * `SUSPENDED` blocks all postings.
  * `CLOSED` is terminal. An account can be closed only with a zero balance and no active holds.
  * System reversals bypass status checks, except for `CLOSED`.
* **Customer status.** The service keeps a projection from `identity.customer.status-changed`. `BLOCKED`, `SUSPENDED`
  and `DISABLED` customers cannot transact. Opening an account needs `ACTIVE` / KYC-verified.
* **Low balance.** `banking.low-balance` is emitted when a debit takes a customer account below
  `finflow.banking.low-balance-threshold` (2000).
* **Self-service deposits** are capped by `finflow.banking.self-deposit-max` (200 000).

## 2. Endpoints

All `/api/**` endpoints need `Authorization: Bearer <access JWT>`. Authorization uses JWT permissions, and the service
layer checks ownership: customers reach only their own accounts, while `accounts:manage` (bank staff) reaches any account.

| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | `/api/v1/accounts` | `accounts:write` | Open SAVINGS/CURRENT. Staff may pass `customerUserId`. |
| GET | `/api/v1/accounts` | `accounts:read` | Keyset pagination (`limit`, `cursor`). Staff can filter by `customerUserId` and `type`. |
| GET | `/api/v1/accounts/{id}` | `accounts:read` | |
| GET | `/api/v1/accounts/{id}/limits` | `accounts:read` | Today's usage against the limits. |
| PATCH | `/api/v1/accounts/{id}/limits` | `accounts:manage` | |
| POST | `/api/v1/accounts/{id}/close` | `accounts:write` or `accounts:manage` | Balance must be 0. |
| POST | `/api/v1/accounts/{id}/suspend` | `accounts:manage` | Body `{reason}` |
| POST | `/api/v1/accounts/{id}/freeze` | `accounts:manage` | Body `{reason}` |
| POST | `/api/v1/accounts/{id}/reactivate` | `accounts:manage` | Body `{reason}` |
| POST | `/api/v1/accounts/{id}/holds` | `accounts:manage` | Optional `expiresAt`. A scheduler expires holds. |
| GET | `/api/v1/accounts/{id}/holds` | `accounts:read` | |
| POST | `/api/v1/accounts/{id}/holds/{holdId}/release` | `accounts:manage` | |
| POST | `/api/v1/accounts/{id}/beneficiaries` | `accounts:write` or `accounts:manage` | Save a payee. At most 20. Account number is stored and returned masked. |
| GET | `/api/v1/accounts/{id}/beneficiaries` | `accounts:read` | |
| DELETE | `/api/v1/accounts/{id}/beneficiaries/{beneficiaryId}` | `accounts:write` or `accounts:manage` | |
| POST | `/api/v1/accounts/{id}/beneficiaries/{beneficiaryId}/transfers` | `accounts:write` or `accounts:manage` | `Idempotency-Key` required. Pays that payee through the external-transfer rail. |
| GET | `/api/v1/accounts/{id}/transactions` | `accounts:read` | Posting history, keyset paginated. |
| GET | `/api/v1/accounts/{id}/statement?from&to` | `accounts:read` | JSON: opening and closing balance, totals, lines. |
| GET | `/api/v1/accounts/{id}/statement.csv?from&to` | `accounts:read` | `text/csv` attachment, escaped against CSV injection. |
| POST | `/api/v1/transactions/deposits` | `accounts:write` or `accounts:manage` | `Idempotency-Key` required |
| POST | `/api/v1/transactions/withdrawals` | `accounts:write` or `accounts:manage` | `Idempotency-Key` required |
| POST | `/api/v1/transactions/transfers` | `accounts:write` or `accounts:manage` | `Idempotency-Key` required |
| POST | `/api/v1/transactions/external-transfers` | `accounts:write` or `accounts:manage` | `Idempotency-Key` required. Returns PENDING. |
| GET | `/api/v1/transactions/external-transfers/{id}` | `accounts:read` | |
| GET | `/api/v1/transactions/{id}` | `accounts:read` | Journal with its postings. |
| POST | `/api/v1/transactions/{id}/reversal` | `accounts:manage` | `Idempotency-Key` required |
| GET | `/internal/v1/accounts/{accountNumber}/owner` | `X-Internal-Token` | Service-to-service only |
| POST | `/internal/v1/accounts/verify-ownership` | `X-Internal-Token` | Service-to-service only |

Other paths:

* `GET /actuator/health` (with liveness and readiness), `/actuator/info` and `/actuator/prometheus` are public.
* OpenAPI is at `/v3/api-docs` and `/swagger-ui.html`. Swagger UI is disabled in `prod` unless `SWAGGER_UI_ENABLED=true`.

### Idempotency

Money-moving POSTs need an `Idempotency-Key` header of at most 64 characters. Keys are scoped per caller.

* **Same key, same body:** returns the stored response with `Idempotent-Replayed: true`. Nothing is posted again.
* **Same key, different body:** returns `409 IDEMPOTENCY_KEY_REUSED`.
* **Same key while the first request is still running:** returns `409 IDEMPOTENCY_IN_PROGRESS`.

The key row, the journal, the balance updates and the outbox events commit in **one** database transaction. A crash
therefore cannot leave a key without its posting, or a posting without its key.

### Errors

Errors are RFC 7807 `application/problem+json` with `type`, `title`, `status`, `detail`, `code`, `correlationId` and
optional `errors[]`. Typical codes:

* `INSUFFICIENT_FUNDS` (422)
* `DAILY_LIMIT_EXCEEDED` (422)
* `ACCOUNT_NOT_ACTIVE` (422)
* `CUSTOMER_BLOCKED` (403)
* `NOT_ACCOUNT_OWNER` (403)
* `IDEMPOTENCY_KEY_REQUIRED` (400)
* `VALIDATION_FAILED` (400)
* `CONCURRENT_MODIFICATION` (409)

## 3. Events

All messages use the platform envelope:

```json
{ "eventId": "uuid", "eventType": "banking.transaction.posted", "version": 1, "occurredAt": "...",
  "source": "banking-service", "correlationId": "...", "aggregateType": "ACCOUNT", "aggregateId": "42",
  "customerUserId": 7, "payload": { } }
```

Account numbers in event payloads are always masked (`********7890`).

**Produced on `banking.events`.** Messages go through the transactional outbox. The Kafka key is the aggregate id. The
headers are `eventId`, `eventType` and `X-Correlation-Id`.

| eventType | When |
|---|---|
| `banking.account.opened` | An account is opened. |
| `banking.account.status-changed` | An account is frozen, suspended, reactivated or closed. |
| `banking.transaction.posted` | A journal is posted. One event per customer account touched. |
| `banking.transaction.reversed` | A reversal is posted. |
| `banking.low-balance` | A debit crosses the low-balance threshold. |
| `banking.wallet-load.completed` / `.failed` | Reply to the wallet saga. |
| `banking.wallet-unload.completed` / `.failed` | Reply to the wallet saga. |
| `banking.credit-disbursement.completed` / `.failed` | Reply to the lending saga. |
| `banking.credit-debit.completed` / `.failed` | Reply to the lending / card saga. |

**Consumed.**

| Topic | eventType | Handling |
|---|---|---|
| `banking.commands` | `banking.wallet-load.requested`, `banking.wallet-unload.requested`, `banking.credit-disbursement.requested`, `banking.credit-debit.requested` | Exactly-once business effect. A redelivered `eventId` is skipped by `processed_events`. A re-published command with the same `sagaId`/`requestId` re-emits the stored reply from `saga_requests`. Business failures produce a `*.failed` reply with `reason`. |
| `identity.events` | `identity.customer.status-changed` | Upserts the `customer_status` projection. Out-of-order events are ignored. |

* Retries use exponential back-off, 3 attempts.
* After the retries, the message goes to `<topic>.DLT` (`banking.commands.DLT`, `identity.events.DLT`).
* Malformed JSON goes to the DLT immediately.
* Unknown event types are ignored.

## 4. Architecture

### HLD

```mermaid
flowchart LR
    client[Web / Mobile] --> gw[api-gateway :18080]
    gw -->|Bearer JWT| acc[banking-service :18085]
    acc -->|JWKS| idp[identity-service :18081]
    wallet[wallet-service] -->|banking.commands| kafka[(Kafka)]
    lending[credit-service] -->|banking.commands| kafka
    idp -->|identity.events| kafka
    kafka --> acc
    acc -->|outbox relay: banking.events| kafka
    kafka -->|banking.events| wallet
    kafka -->|banking.events| lending
    kafka -->|banking.events| notif[notification-service]
    acc --> db[(MySQL schema: account)]
    svc[other services] -->|X-Internal-Token /internal/v1| acc
```

### LLD: components

```mermaid
flowchart TB
    subgraph web[Web layer]
        cid[CorrelationIdFilter] --> itf[InternalTokenFilter] --> jwt[JwtAuthFilter]
        jwt --> ctl[AccountController / TransactionController / StatementController / InternalAccountController]
        ctl --> pdh[ProblemDetailsHandler RFC 7807]
    end
    ctl --> idem[IdempotencyService]
    idem --> txs[TransactionService]
    ctl --> as[AccountService / HoldService]
    txs --> ledger[LedgerService]
    as --> locker[AccountLocker: SELECT ... FOR UPDATE, ascending ids]
    ledger --> locker
    ledger --> limits[DailyLimitService]
    ledger --> outbox[OutboxService]
    txs --> rail[SimulatedRail + ExternalTransferProcessor]
    cons1[BankingCommandConsumer] --> saga[BankingCommandHandler] --> ledger
    saga --> inbox[InboxService processed_events]
    cons2[IdentityEventsConsumer] --> css[CustomerStatusService]
    relay[OutboxRelay: FOR UPDATE SKIP LOCKED] --> kafkaP[KafkaTemplate]
    ledger --> audit[AuditService]
```

### LLD: data model

```mermaid
erDiagram
    accounts ||--o{ ledger_postings : has
    journal_entries ||--|{ ledger_postings : contains
    journal_entries |o--o| journal_entries : "reversal_of / reversed_by"
    accounts ||--o{ holds : has
    accounts ||--o{ external_transfers : debits
    journal_entries ||--o| external_transfers : initiates
    accounts {
        bigint id PK
        char account_number UK
        varchar type
        varchar normal_balance
        varchar status
        decimal ledger_balance
        decimal available_balance
        bigint version
    }
    journal_entries {
        varchar id PK
        varchar type
        varchar reference
        varchar channel
        varchar status
        decimal total_amount
        varchar idempotency_key
    }
    ledger_postings {
        bigint id PK
        varchar journal_id FK
        bigint account_id FK
        varchar direction
        decimal amount
        decimal balance_after
    }
    idempotency_keys {
        varchar caller
        varchar idempotency_key
        varchar request_hash
        mediumtext response_body
    }
    outbox_events {
        bigint id PK
        varchar event_id UK
        varchar event_type
        varchar status
    }
    processed_events { varchar event_id PK }
    saga_requests {
        varchar request_type
        varchar request_id
        varchar status
        mediumtext reply_payload
    }
```

### LLD: internal transfer

```mermaid
sequenceDiagram
    participant C as Client
    participant T as TransactionController
    participant I as IdempotencyService
    participant L as LedgerService
    participant DB as MySQL
    participant R as OutboxRelay
    participant K as Kafka
    C->>T: POST /transactions/transfers (Idempotency-Key)
    T->>I: execute(caller, key, hash(body))
    I->>DB: INSERT idempotency_keys (placeholder)
    alt key already exists
        I-->>T: stored response (Idempotent-Replayed: true) or 409
    else new key
        I->>L: post(journal)
        L->>DB: SELECT accounts ... FOR UPDATE (ascending id)
        L->>L: status, funds, daily-limit checks
        L->>DB: INSERT journal_entries + ledger_postings, UPDATE balances
        L->>DB: INSERT outbox_events (transaction.posted x2)
        I->>DB: UPDATE idempotency_keys (response) and COMMIT
        I-->>T: 201 (Idempotent-Replayed: false)
    end
    R->>DB: claim NEW rows (FOR UPDATE SKIP LOCKED)
    R->>K: send banking.events
    R->>DB: mark PUBLISHED
```

### LLD: wallet-load saga step

```mermaid
sequenceDiagram
    participant W as wallet-service
    participant K as Kafka
    participant H as BankingCommandHandler
    participant DB as MySQL
    W->>K: banking.wallet-load.requested (eventId, sagaId)
    K->>H: deliver
    H->>DB: processed_events contains eventId?
    alt duplicate delivery
        H-->>K: skip (ack)
    else
        H->>DB: BEGIN; INSERT processed_events
        H->>DB: saga_requests(WALLET_LOAD, sagaId) exists?
        alt re-published command
            H->>DB: INSERT outbox (stored reply); COMMIT
        else first time
            H->>DB: post journal (customer to WALLET_SETTLEMENT)
            H->>DB: INSERT saga_requests COMPLETED + outbox wallet-load.completed; COMMIT
        end
    end
    Note over H,DB: Business error: rollback, then a second tx records FAILED + wallet-load.failed
```

### Concurrency and consistency

* **Pessimistic locks.** Accounts are locked with `PESSIMISTIC_WRITE` in ascending id order, which prevents deadlocks.
  Reversals lock the original journal first.
* **Isolation.** Hikari runs at `READ_COMMITTED`, so the balance and limit reads that follow a lock see the latest
  committed data.
* **Optimistic version.** `@Version` on aggregates is a second line of defence. A lock or version conflict maps to
  `409 CONCURRENT_MODIFICATION`; retry with the same Idempotency-Key.
* **Outbox.** Events are written in the business transaction and published by `OutboxRelay`.
  * Delivery is at-least-once, so consumers deduplicate by `eventId`.
  * A failed send is retried with back-off and marked `FAILED` after `finflow.outbox.max-attempts`.
* **Failure audit.** Audit for a failed request is written after the business transaction has rolled back.

## 5. Configuration

| Variable | Default (dev) | Purpose |
|---|---|---|
| `SERVER_PORT` | `18085` | HTTP port |
| `DB_URL` | `jdbc:mysql://localhost:3307/account?...` | JDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | `account_svc` / `finflow` | DB credentials. No default in `prod`. |
| `DB_POOL_SIZE` | `20` | Hikari pool size |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka |
| `KAFKA_CONSUMER_GROUP` | `banking-service` | Consumer group |
| `KAFKA_CREATE_TOPICS` | `true` (`false` in prod) | Create topics and DLTs at startup |
| `KAFKA_LISTENERS_ENABLED` | `true` | Start consumers |
| `OUTBOX_ENABLED` / `OUTBOX_POLL_MS` | `true` / `500` | Outbox relay |
| `IDENTITY_JWKS_URL` | `http://localhost:18081/.well-known/jwks.json` | JWKS endpoint |
| `IDENTITY_ISSUER` | `finflow-identity` | Expected `iss` |
| `INTERNAL_API_TOKEN` | `dev-internal-token-change-me` | Token for `/internal/**`. No default in `prod`. |
| `EXTERNAL_SETTLE_DELAY_SECONDS` | `30` | Settlement delay on the simulated rail |
| `EXTERNAL_SCHEDULER_ENABLED` | `true` | External-transfer settlement scheduler |
| `TRACING_SAMPLING_PROBABILITY` | `0.1` | Micrometer tracing |
| `SWAGGER_UI_ENABLED` | `false` in prod | Swagger UI |

Product rules live under `finflow.banking.*` in `application.properties`: minimum balances, overdraft, daily limits,
low-balance threshold, self-deposit cap, statement range, and the blocked or allowed customer statuses.

The `prod` profile, which the Docker image enables, has **no secret defaults**. Startup fails if `DB_URL`,
`DB_USERNAME`, `DB_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`, `IDENTITY_JWKS_URL` or `INTERNAL_API_TOKEN` is missing.

## 6. Running

The commands below assume the repo root is your working directory.

### Standalone

```bash
docker compose up -d mysql kafka   # shared infra (MySQL on :3307)
# One-off, as root: CREATE DATABASE account; CREATE USER 'account_svc'@'%' IDENTIFIED BY 'finflow';
#                   GRANT ALL ON account.* TO 'account_svc'@'%';
cd banking-service
source ../finflow-env.sh
mvn -s ../maven-settings.xml spring-boot:run
```

### Docker

```bash
cd banking-service
docker build -t finflow/banking-service .
# or from the repo root
docker compose up -d banking-service
```

The image is multi-stage: Maven + JDK 21 for the build, then a JRE 21 runtime. It runs as non-root uid `10001`, and
its `HEALTHCHECK` probes `/actuator/health/liveness`.

## 7. Testing

```bash
cd banking-service && source ../finflow-env.sh
mvn -s ../maven-settings.xml test      # unit + WebMvc slice tests (no Docker)
mvn -s ../maven-settings.xml verify    # + Testcontainers ITs (needs Docker)
```

**Unit tests:**

* `LedgerServiceTest`: balancing, minimum balance, overdraft, limits, lock order, reversal, status rules, currency.
* `DailyLimitServiceTest`
* `IdempotencyServiceTest`
* `AccountNumberGeneratorTest`
* `CommonUtilitiesTest`

**WebMvc slice tests:**

* `TransactionControllerWebMvcTest`: 401, missing key, 201 and replay header, validation, 422 problem, 403 on reversal.
* `InternalAccountControllerWebMvcTest`

**Integration tests** (MySQL 8.4 and Kafka 3.8 via Testcontainers). These are skipped when Docker is unavailable.

* `ConcurrentWithdrawalIT`: 20 parallel withdrawals of 100 on a balance of 1000. Exactly 10 succeed and the balance
  never goes negative.
* `IdempotentTransferIT`: the same key sent sequentially and concurrently produces exactly one journal. A changed body
  gives `IDEMPOTENCY_KEY_REUSED`.
* `WalletLoadRedeliveryIT`: the same message is redelivered, then the saga re-publishes it with a new eventId. The
  result is one journal and two identical `completed` replies. Insufficient funds produces a `failed` reply.

**Postman:** import `postman/banking-service.postman_collection.json`, then set `baseUrl`, `accessToken`,
`employeeToken` and `internalToken`. Requests save the ids they create for later requests.

## 8. Known limitations

* **Cash vault shards.** Deposits, withdrawals and external settlements post to one of 16 `CASH_VAULT_00`–`CASH_VAULT_15`
  rows, chosen from the idempotency key or transfer id. The original `CASH_VAULT` row remains for older journals.
  Reported cash is the sum of the control account and the shards. Rails stay simulated.
* **Single currency.** Only INR is used in practice. Cross-currency postings are rejected; there is no FX.
* **Simulated rail.** Settlement is driven by a local scheduler, with no real NEFT/IMPS integration. Bank code `FAIL`
  or a beneficiary account ending in `0000` forces a failure. Saved payees use this same rail.
* **Outbox delivery.** Delivery is at-least-once with no ordering guarantee across aggregates. Consumers must be
  idempotent.
* **No interest or fees.** Interest accrual, fees and statement e-mailing are out of scope.
