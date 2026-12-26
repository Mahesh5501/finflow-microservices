# FinFlow Digital Banking Platform — Design Reference

This is a target and learning design reference, not proof of current implementation. For implemented
behavior, use [actual architecture](../ARCHITECTURE.md), [service ownership](../SERVICE_CATALOG.md),
[service dependencies](../SERVICE_DEPENDENCIES.md), [permissions](../PERMISSIONS.md), and the service
source/READMEs. This reference includes proposed capabilities that may not exist in the running code.

> Compliance disclaimer: payment rails, card networks, KYC vendors and SMS/email gateways are
> **simulated**. Nothing here claims PCI DSS, RBI/PSD2/banking regulatory or production compliance.
> Those require controls, audits and independent validation beyond working software.

## 1. Services

| Service | Port | Package root | MySQL schema | Responsibility |
|---|---|---|---|---|
| api-gateway | 18080 | `com.finflow.apigateway` | — (Redis) | Single entry point, JWT validation, routing, rate limiting, CORS, correlation IDs, circuit breakers |
| identity-service | 18081 | `com.finflow.identity` | `identity` | Users, login, access + refresh tokens, JWKS, RBAC roles, customer profile, KYC, documents, customer status, orgs (merchants), audit |
| wallet-service | 18082 | `com.finflow.wallet` | `wallet` | Wallets with own double-entry ledger, top-up, P2P, bank↔wallet saga, limits, refunds, freeze; integration API for commerce |
| commerce-service | 18083 | `com.finflow.commerce` | `commerce` | Catalogue, cart, coupons, orders, returns; pays via wallet |
| notification-service | 18084 | `com.finflow.notification` | `notification` | Event-driven EMAIL / SMS (mock) / IN_APP notifications, preferences, retries, DLT |
| banking-service | 18085 | `com.finflow.banking` | `account` | Savings/current accounts, double-entry general ledger, deposits, withdrawals, internal/external transfers, holds, reversals, limits, statements, wallet saga participant |
| credit-service | 18086 | `com.finflow.credit` | `credit` | Credit cards (application → scoring → approval → issuance → activation → PIN → block), card transactions, billing cycles, statements, minimum due, payments, interest, late fees, disputes; loans (eligibility, EMI, schedule, disbursement, repayment) |
| chat-service | 18087 | `com.finflow.chat` | `chat` | Direct conversations, message history, read positions, WebSocket delivery, optional Redis presence and Kafka events |
| streaming-service | 18088 | `com.finflow.streaming` | `stream` | Video upload, publication, catalogue and playback; local file storage or optional MinIO |

The former `card-application-service`, `credit-rating-service`, `card-activation-service` and
`pin-management-service` are **consolidated into credit-service** and removed.

Each of the nine backend services is an independent Maven project with its own Spring Boot app,
schema, Dockerfile, README and tests; the repository also has the shared `finflow-common` library.
There is no root Maven aggregator. Postman collections cover selected services and workflows.
Small cross-cutting classes (JWT filter, correlation filter, outbox, inbox, masking) remain duplicated
where that keeps each service independently deployable.

## 2. Technology baseline (all JVM services)

- Java 21, Spring Boot 3.5.6 parent. Build: `mvn -B -s ../maven-settings.xml verify` (settings resolve from Maven Central).
- Web MVC (gateway: WebFlux + Spring Cloud Gateway 2025.0.x), Security, Data JPA, Validation, Actuator,
  `micrometer-registry-prometheus`, `micrometer-tracing-bridge-brave`, Spring Kafka, Flyway (`flyway-core` + `flyway-mysql`),
  `springdoc-openapi-starter-webmvc-ui` **2.8.13**, MySQL connector, JJWT 0.12.6 (identity signs; others verify via JWKS).
- Tests: JUnit 5, Mockito, `spring-boot-starter-test`, `spring-security-test`, `spring-kafka-test`, H2 (fast slice tests),
  Testcontainers **1.21.4** (`junit-jupiter`, `mysql`, `kafka`) + `spring-boot-testcontainers` for integration tests.
  Set `<testcontainers.version>1.21.4</testcontainers.version>` in POM properties.
  Integration tests are named `*IT.java`, run by failsafe (`maven-failsafe-plugin`) during `verify`,
  and are annotated `@Testcontainers(disabledWithoutDocker = true)`.
- `spring.jpa.hibernate.ddl-auto=validate` in main config, Flyway owns the schema. Test slices may use H2 with
  `spring.flyway.enabled=false` + `ddl-auto=create-drop`; ITs use MySQL Testcontainers with Flyway on.
- Lombok: not used in new services. Constructor injection, records for DTOs, explicit imports, 4-space indent.
- Money: `BigDecimal` only, `DECIMAL(19,4)` columns, `RoundingMode.HALF_EVEN`, currency `CHAR(3)` (default `INR`).
  Never `double`/`float` for money or rates (rates are `DECIMAL(9,6)` / `BigDecimal`).
- No secrets in code: every credential/URL comes from env with dev-only defaults in `application.properties`
  that are overridden in compose (`${DB_PASSWORD:finflow}` style). `application-prod.properties` has no defaults for secrets.

## 3. Security

- identity-service issues RS256 access JWT (15 min) + opaque rotating refresh token (7 days, stored hashed, reuse detection
  revokes the family). JWKS at `GET /.well-known/jwks.json` (identity port, not via gateway auth).
- Access token claims: `sub` (userId), `email`, `roles` (list: `CUSTOMER`, `BANK_EMPLOYEE`, `ADMIN`),
  `permissions` (list of `domain:action`), `orgIds` (merchant orgs), `customerStatus`, `iss=finflow-identity`, `jti`.
- Permissions per role (config in identity `application.properties`, `identity.authorization.role.<ROLE>=...`):
  - CUSTOMER: `profile:read,profile:write,accounts:read,accounts:write,cards:read,cards:write,loans:read,loans:write,wallet:read,wallet:write,commerce:read,commerce:write,notifications:read,notifications:write`
  - BANK_EMPLOYEE: CUSTOMER read perms + `kyc:review,accounts:manage,cards:manage,loans:manage,wallet:manage,customers:read,notifications:read`
  - ADMIN: everything above + `admin:all,audit:read,customers:manage`
  - Merchant org roles (existing ORG_ADMIN/FINANCE_OPERATOR/MEMBER) additionally grant `commerce:merchant`.
- Services authorize with `hasAuthority("<perm>")`; ownership is checked in the service layer (customer can only touch own resources unless it has the `*:manage` permission).
- Service-to-service calls carry the caller's JWT (user context) **or** an internal token: header `X-Internal-Token`
  matched against env `INTERNAL_API_TOKEN` for `/internal/**` endpoints, which are never routed by the gateway.
- Gateway: Redis token-bucket rate limiting per user/IP, CORS allow-list from env, strips inbound `X-Internal-Token`.
- Audit logging: each service writes an `audit_log` table for state-changing money/security operations
  (actor, action, resource, result, correlationId, timestamp). No PII values in audit details.
- Data masking: never log passwords, tokens, PAN, CVV, PIN, full account numbers, OTPs, document numbers.
  Use `Masking.pan("4111111111111111") -> "411111******1111"`, `Masking.account(..)` → last 4, `Masking.email(..)` → `j***@d***.com`.
  Card PAN stored only as last4 + an HMAC token (simulated vault); PIN stored as salted hash (BCrypt).
  CVV never stored.

## 4. API conventions

- Base path `/api/v1/...` (customer + employee), `/internal/v1/...` (service-to-service, not via gateway), `/actuator/**`.
- OpenAPI at `/v3/api-docs`, Swagger UI at `/swagger-ui.html` per service.
- Idempotency: all money-moving POSTs require header `Idempotency-Key` (≤ 64 chars). Stored in `idempotency_keys`
  (key, caller, request_hash, response_status, response_body, created_at) with unique (caller,key).
  Same key + same body → replay stored response; same key + different body → `409 IDEMPOTENCY_KEY_REUSED`.
- Correlation: header `X-Correlation-Id` (gateway generates if absent), put in MDC `correlationId`, echoed in response,
  propagated on REST calls and as Kafka header + envelope field. Log pattern includes `%X{correlationId}`.
- Errors: RFC 7807 `application/problem+json` with `type`, `title`, `status`, `detail`, `code`, `correlationId`, `errors[]` (field validation).
- Cursor pagination for lists: `?limit=20&cursor=<opaque>`; response `{ "items": [...], "nextCursor": "...|null", "hasMore": bool }`.
  Cursor = Base64URL of `"<createdAt epochMillis>:<id>"`, ordered by `(created_at DESC, id DESC)`.
- Optimistic locking (`@Version`) on aggregates; pessimistic `SELECT ... FOR UPDATE` for balance mutation, always locking
  rows in ascending id order to avoid deadlocks.

## 5. Kafka

- Bootstrap: `KAFKA_BOOTSTRAP_SERVERS` (compose `kafka:29092`, host `localhost:9092`).
- Topics (3 partitions in compose, key = aggregate id so per-aggregate ordering holds):

| Topic | Producer | Consumers |
|---|---|---|
| `identity.events` | identity | notification, account (customer status), credit |
| `banking.events` | account | notification, wallet (saga replies), credit (loan disbursed/payment results) |
| `banking.commands` | wallet, credit | account |
| `credit.events` | credit | notification |
| `wallet.events` | wallet | notification, commerce |
| `commerce.events` | commerce | notification |
| `<topic>.DLT` | error handler | ops / replay |

- Envelope (JSON, event versioning via `eventType` + `version`; consumers ignore unknown fields and unknown types):

```json
{
  "eventId": "uuid",
  "eventType": "banking.transaction.posted",
  "version": 1,
  "occurredAt": "2026-12-18T09:00:00Z",
  "source": "banking-service",
  "correlationId": "uuid",
  "aggregateType": "ACCOUNT",
  "aggregateId": "ACC-...",
  "customerUserId": 42,
  "payload": { }
}
```

- Producers use the **transactional outbox**: business change + `outbox_events` row in one DB transaction; a scheduled
  relay (`finflow.outbox.poll-ms`, default 500) publishes with `acks=all`, idempotent producer, marks `PUBLISHED`,
  retries with backoff, marks `FAILED` after N attempts. Payloads contain no secrets/PAN.
- Consumers are **idempotent**: `processed_events(event_id PK, consumer, processed_at)` inserted in the same transaction
  as the side effect; duplicate → skip. `DefaultErrorHandler` with exponential backoff (3 retries) then
  `DeadLetterPublishingRecoverer` to `<topic>.DLT`. Manual-ack not required (record ack after successful tx).
- Event types (payload fields listed are the contract):
  - identity.events: `identity.customer.registered` {userId,email,fullName,phone?}, `identity.profile.updated` {userId,email?,phone?}, `identity.kyc.submitted` {userId},
    `identity.kyc.approved` {userId}, `identity.kyc.rejected` {userId,reason}, `identity.customer.status-changed` {userId,status}
  - banking.events: `banking.account.opened` {accountId,accountNumberMasked,type,currency},
    `banking.account.status-changed` {accountId,status}, `banking.transaction.posted` {transactionId,accountId,type,direction,amount,currency,balanceAfter,reference},
    `banking.transaction.reversed` {transactionId,originalTransactionId,amount},
    `banking.low-balance` {accountId,availableBalance,minimumBalance},
    `banking.wallet-load.completed|failed` {sagaId,walletId,accountId,amount,reason?},
    `banking.wallet-unload.completed|failed` {sagaId,walletId,accountId,amount,reason?},
    `banking.credit-disbursement.completed|failed` {requestId,loanId,accountId,amount,reason?},
    `banking.credit-debit.completed|failed` {requestId,referenceType,referenceId,accountId,amount,reason?}
  - banking.commands: `banking.wallet-load.requested` {sagaId,walletId,accountId,customerUserId,amount,currency},
    `banking.wallet-unload.requested` {sagaId,walletId,accountId,customerUserId,amount,currency},
    `banking.credit-disbursement.requested` {requestId,loanId,accountId,amount,currency},
    `banking.credit-debit.requested` {requestId,referenceType(CARD_PAYMENT|LOAN_REPAYMENT),referenceId,accountId,amount,currency}
  - credit.events: `credit.card.application-submitted|approved|rejected`, `credit.card.issued`, `credit.card.activated`,
    `credit.card.blocked`, `credit.card.pin-changed`, `credit.card.transaction-posted`, `credit.statement.generated`
    {statementId,cardLast4,totalDue,minimumDue,dueDate}, `credit.payment.received`, `credit.fee.charged`,
    `credit.dispute.opened|resolved`, `credit.loan.applied|approved|rejected|disbursed`, `credit.loan.emi-paid`, `credit.loan.overdue`
    (card fields: `cardLast4` only)
  - wallet.events: `wallet.created`, `wallet.topped-up`, `wallet.transfer.completed`, `wallet.payment.captured`,
    `wallet.refund.completed`, `wallet.frozen`, `wallet.unfrozen`, `wallet.bank-load.completed|failed`, `wallet.bank-unload.completed|failed`
  - commerce.events: `commerce.order.placed`, `commerce.order.paid`, `commerce.order.cancelled`, `commerce.order.refunded`, `commerce.return.approved`

## 6. Sagas

**Bank → Wallet load (choreography with compensation-free reply):**
1. `POST /api/v1/wallets/{id}/load-from-bank` (Idempotency-Key) → wallet creates `bank_transfer_saga` (PENDING) and outbox `banking.wallet-load.requested`.
2. account consumes, debits customer account → credits GL `WALLET_SETTLEMENT` (double entry), outbox `banking.wallet-load.completed` (or `failed` when insufficient funds / not owner / frozen).
3. wallet consumes reply: completed → credits wallet ledger (debit `BANK_SETTLEMENT` system wallet account), saga COMPLETED, emits `wallet.bank-load.completed`; failed → saga FAILED, emits `wallet.bank-load.failed`.

**Wallet → Bank unload (with compensation):**
1. wallet debits wallet into `PENDING_UNLOAD` hold (ledger), saga PENDING, outbox `banking.wallet-unload.requested`.
2. account credits account from `WALLET_SETTLEMENT`, replies completed/failed.
3. wallet: completed → finalize hold to `BANK_SETTLEMENT`; failed → **compensate** (release hold back to wallet), saga COMPENSATED.
4. Timeout job: sagas PENDING > 5 min are re-published (idempotent on sagaId in account).

**Loan disbursement / card & loan payments:** credit-service emits `banking.credit-disbursement.requested` / `banking.credit-debit.requested`;
account posts against GL `LOAN_DISBURSEMENT` / `CARD_SETTLEMENT` / `LOAN_REPAYMENT` and replies; credit updates loan/card state on reply.

## 7. Core-banking ledger model

- `accounts` (customer & GL/system accounts): id, account_number (unique, 12 digits + Luhn check digit, prefix `50` savings, `60` current,
  `90` GL), customer_user_id (null for GL), type (SAVINGS|CURRENT|GL), gl_code, currency, status (PENDING|ACTIVE|SUSPENDED|FROZEN|CLOSED),
  ledger_balance, available_balance, minimum_balance, overdraft_limit (current only), daily_withdrawal_limit, daily_transfer_limit, version.
- `journal_entries` (one business transaction): id (uuid), type, reference, idempotency_key, status (POSTED|REVERSED), reversal_of, created_by, correlation_id.
- `ledger_postings` (≥2 per journal): journal_id, account_id, direction (DEBIT|CREDIT), amount (>0), balance_after. Invariant: Σdebits = Σcredits per journal,
  enforced in code before commit; postings are immutable (append-only; corrections via reversing journal).
- Customer liability accounts are credit-normal: deposit = debit `CASH_VAULT` GL / credit customer; withdrawal = debit customer / credit `CASH_VAULT`.
- External transfers: debit customer → credit `EXTERNAL_CLEARING` GL, `external_transfers` row (SIMULATED rail: PENDING→SETTLED|FAILED by scheduler; FAILED auto-reverses).
- `holds` reduce available balance (ledger − holds = available).
- Daily limits computed from postings in current business day (Asia/Kolkata) per account and type.
- Statements: date range → opening balance, postings, closing balance (from `balance_after`), JSON + CSV.

## 8. Credit-service model highlights

- Card application → automatic scoring (simulated bureau: deterministic from income/obligations/age/kyc) → APPROVED with limit tiers or REJECTED/MANUAL_REVIEW.
- Card account: credit_limit, available_credit, outstanding (principal), billed/unbilled, cycle_day, apr (`DECIMAL(9,6)`), status (ISSUED|ACTIVE|BLOCKED|CLOSED).
- Card ledger: `card_transactions` (PURCHASE, REFUND, PAYMENT, INTEREST, LATE_FEE, DISPUTE_CREDIT, DISPUTE_REVERSAL) — idempotent by merchant reference.
- Statement generation (scheduler + admin trigger): total due = previous balance − payments + purchases + fees + interest; minimum due =
  max(5% of total due, ₹200) capped at total due; due date = statement date + 20 days. Interest (APR/365 × daily balance, simplified average daily balance) charged when previous statement not paid in full; late fee slab when minimum due unpaid by due date.
- Loans: eligibility (score ≥ 650, FOIR ≤ 50%), EMI = P·r·(1+r)^n / ((1+r)^n − 1) with `MathContext.DECIMAL128`, full amortization schedule,
  outstanding principal tracking, prepayment, overdue marking + penalty.

## 9. Infrastructure

- Shared infrastructure is in `infrastructure/docker-compose.yml`: mysql (one server, one schema + one user per service, created by `infrastructure/mysql/init/*.sh`),
  redis, kafka (KRaft) + `kafka-init` topic creation, Mailpit, and opt-in Prometheus/Grafana via the `observability` profile.
- Each backend app and the web app has a self-contained `<app>/docker-compose.yml`. Apps connect through the external `finflow-net`;
  root launchers bring up infrastructure first, then the requested apps in dependency-aware order. `.env` is git-ignored.
- Observability: `/actuator/prometheus` on every service, Prometheus scrape config `infrastructure/prometheus/prometheus.yml`,
  Grafana dashboard `infrastructure/grafana/dashboards/finflow-overview.json`.
