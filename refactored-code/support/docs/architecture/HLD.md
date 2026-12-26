# FinFlow Digital Banking Platform — High-Level Design (HLD)

> Target high-level design; this is not the source of truth for current code. For implemented behavior, use
> [`../ARCHITECTURE.md`](../ARCHITECTURE.md), [`../SERVICE_CATALOG.md`](../SERVICE_CATALOG.md), and
> [`../SERVICE_DEPENDENCIES.md`](../SERVICE_DEPENDENCIES.md). The intended platform design is in
> [`PLATFORM_DESIGN_REFERENCE.md`](PLATFORM_DESIGN_REFERENCE.md).
> Low-level design (per-service components, ER diagrams, sequences): [`LLD.md`](LLD.md).
> Interview/design guide: [`../system-design/README.md`](../system-design/README.md).

> **Compliance disclaimer.** Payment rails, card networks, credit bureaus, KYC vendors and SMS/email
> gateways are **simulated**. FinFlow is a learning/reference platform. Nothing here claims PCI DSS,
> RBI, PSD2, SOC 2 or any banking regulatory compliance; those require organisational controls,
> audits and independent validation beyond working software.

---

## 1. Goals and scope

| Goal | How it is met |
|---|---|
| Realistic digital-banking domain | Accounts + general ledger, transfers, wallet, credit cards, loans, commerce, notifications |
| Money correctness | Double-entry ledgers, `BigDecimal` + `DECIMAL(19,4)`, idempotency keys, pessimistic locks on balances |
| Independent deployability | 7 independent Maven projects, database-per-service, no shared library |
| Reliable async integration | Transactional outbox, idempotent consumers, retries + DLT on Kafka |
| Secure by default | RS256 JWT + JWKS, rotating refresh tokens, RBAC permissions, ownership checks, internal token, masking |
| Operable | Correlation IDs, Prometheus metrics, Grafana dashboard, alert rules, health checks |

Out of scope: real payment networks, real KYC/bureau vendors, HSM/vault, multi-region, regulatory reporting.

---

## 2. System context

```mermaid
flowchart LR
    customer["Retail customer<br/>web / mobile / Postman"]
    employee["Bank employee<br/>KYC review, ops"]
    admin["Platform admin"]
    merchant["Merchant org user"]

    subgraph finflow["FinFlow platform"]
        gw["API Gateway :18080"]
    end

    rails["Simulated external rails<br/>NEFT / IMPS style clearing"]
    bureau["Simulated credit bureau<br/>deterministic scoring"]
    mail["Mailpit SMTP sink :1025 / UI :8025"]
    sms["Mock SMS gateway<br/>sms_outbox table"]

    customer -->|HTTPS REST + JWT| gw
    employee -->|HTTPS REST + JWT| gw
    admin -->|HTTPS REST + JWT| gw
    merchant -->|HTTPS REST + JWT| gw
    finflow -.->|settlement scheduler| rails
    finflow -.->|scoring function| bureau
    finflow -->|SMTP| mail
    finflow -.->|mock send| sms
```

Actors map to roles `CUSTOMER`, `BANK_EMPLOYEE`, `ADMIN` and merchant org roles (`ORG_ADMIN`,
`FINANCE_OPERATOR`, `MEMBER`, which add `commerce:merchant`).

---

## 3. Container / component view

```mermaid
flowchart TB
    client["Clients"] --> gw

    subgraph edge["Edge"]
        gw["api-gateway :18080<br/>Spring Cloud Gateway WebFlux<br/>JWT, routing, rate limit, CORS, CB"]
    end

    subgraph services["Domain services - Spring Boot 3.5 / Java 21"]
        idn["identity-service :18081<br/>users, tokens, JWKS, RBAC, KYC, orgs"]
        cb["banking-service :18085<br/>accounts, GL, transfers, statements"]
        cr["credit-service :18086<br/>cards, billing, disputes, loans"]
        wal["wallet-service :18082<br/>wallet ledger, P2P, bank saga"]
        com["commerce-service :18083<br/>catalogue, cart, orders, returns"]
        ntf["notification-service :18084<br/>email, SMS mock, in-app"]
    end

    subgraph data["Data - one MySQL 8.4 server, one schema + user per service"]
        s_id[("identity")]
        s_cb[("core_banking")]
        s_cr[("credit")]
        s_wal[("wallet")]
        s_com[("commerce")]
        s_ntf[("notification")]
    end

    redis[("Redis 7.4<br/>rate-limit buckets, OTP/cache")]

    subgraph kafka["Kafka 3.8 KRaft - 3 partitions per topic"]
        t_id["identity.events"]
        t_bk["banking.events"]
        t_cmd["banking.commands"]
        t_cr["credit.events"]
        t_wal["wallet.events"]
        t_com["commerce.events"]
        t_dlt["*.DLT"]
    end

    subgraph obs["Observability"]
        prom["Prometheus :9090"]
        graf["Grafana :3000"]
    end
    mailpit["Mailpit :8025"]

    gw --> idn & cb & cr & wal & com & ntf
    gw --> redis
    gw -. JWKS .-> idn
    idn --> s_id
    idn --> redis
    cb --> s_cb
    cr --> s_cr
    wal --> s_wal
    com --> s_com
    ntf --> s_ntf
    com -->|REST internal| wal

    idn --> t_id
    cb --> t_bk
    wal --> t_cmd
    cr --> t_cmd
    cr --> t_cr
    wal --> t_wal
    com --> t_com
    ntf --> mailpit

    prom -->|scrape /actuator/prometheus| gw & idn & cb & cr & wal & com & ntf
    graf --> prom
```

### Component responsibilities

| Component | Responsibility | Key tech |
|---|---|---|
| api-gateway | Single entry, JWT validation (JWKS), route by path prefix, Redis token-bucket rate limit, CORS allow-list, strips `X-Internal-Token`, generates `X-Correlation-Id`, circuit breaker + GET retry per route, 1 MB request cap | Spring Cloud Gateway 2025.0 (WebFlux), Resilience4j, Redis |
| identity-service | Registration, login, RS256 access token, rotating refresh token, JWKS, roles/permissions, customer profile, KYC + documents, customer status, merchant orgs, audit | JJWT 0.12.6, BCrypt, Flyway |
| banking-service | Savings/current accounts, GL accounts, double-entry journals, deposits/withdrawals, internal/external transfers, holds, reversals, limits, statements; saga participant for wallet and credit | JPA, pessimistic locks, outbox |
| credit-service | Card application, scoring, issuance, activation, PIN, block, card transactions, billing cycles, statements, payments, interest, late fee, disputes; loans (eligibility, EMI, schedule, disbursement, repayment, overdue) | `BigDecimal` + `MathContext.DECIMAL128`, schedulers |
| wallet-service | Wallet double-entry ledger, top-up, P2P, bank↔wallet sagas, limits, freeze, payments/refunds for commerce | Outbox, saga table, timeout job |
| commerce-service | Catalogue, cart, coupons, orders, returns; pays and refunds via wallet internal API | REST client + idempotency keys |
| notification-service | Consumes all `*.events`, fans out to EMAIL (Mailpit), SMS (mock `sms_outbox`), IN_APP; preferences, retries, DLT | Spring Kafka, JavaMail |

---

## 4. Deployment view (docker compose)

```mermaid
flowchart TB
    subgraph host["Developer host - docker compose project finflow, network finflow-net"]
        direction TB
        mysql["mysql:8.4<br/>host 3307 to 3306<br/>init: infrastructure/mysql/init"]
        redis["redis:7.4-alpine<br/>6379, AOF on"]
        kafka["apache/kafka:3.8.1 KRaft<br/>9092 external, 29092 internal"]
        kinit["kafka-init<br/>create-topics.sh, one-shot"]
        mailpit["mailpit v1.21<br/>1025 SMTP, 8025 UI"]
        idn["identity-service 18081"]
        cb["banking-service 18085"]
        cr["credit-service 18086"]
        wal["wallet-service 18082"]
        com["commerce-service 18083"]
        ntf["notification-service 18084"]
        gw["api-gateway 18080"]
        prom["prometheus v3.1.0 9090"]
        graf["grafana 11.4.0 3000"]
    end

    kafka --> kinit
    mysql --> idn
    redis --> idn
    kinit --> idn
    idn --> cb & cr & wal & ntf
    wal --> com
    idn & cb & cr & wal & com & ntf --> gw
    redis --> gw
    prom --> graf
```

Startup ordering is enforced with `depends_on: condition: service_healthy` (services) and
`service_completed_successfully` (`kafka-init`). Every app container has a TCP-based `/actuator/health`
healthcheck, a 768 MB memory limit, `-XX:MaxRAMPercentage=75` and JSON log rotation.

| Concern | Compose decision |
|---|---|
| Secrets | Only from `.env` (git-ignored) created by the root `init-env.sh` helper; `${VAR:?}` makes compose fail fast if missing |
| Schema isolation | `01-create-schemas.sh` creates one schema + one least-privilege user per service |
| MySQL isolation level | `--transaction-isolation=READ-COMMITTED` (locks are explicit where needed) |
| Kafka topics | `KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`; topics + `.DLT` created by `kafka-init` (3 partitions, 7 d retention; DLT 30 d) |
| Volumes | mysql, redis, kafka, identity documents, prometheus, grafana |
| Host ports | 18080–18086 services, 3307 MySQL, 6379 Redis, 9092 Kafka, 8025 Mailpit, 9090 Prometheus, 3000 Grafana |

Moving to Kubernetes is described in [`../system-design/26-deployment-and-scaling.md`](../system-design/26-deployment-and-scaling.md).

---

## 5. Data ownership

Each service owns exactly one schema; no cross-schema joins or foreign keys. Cross-service references are
opaque IDs (for example `customer_user_id`, `wallet_id`, `account_id`) validated through APIs or events.

| Service | Schema / DB user | Key tables |
|---|---|---|
| identity-service | `identity` / `identity_svc` | `users`, `user_roles`, `refresh_tokens`, `customer_profiles`, `kyc_submissions`, `kyc_documents`, `organisations`, `org_memberships`, `outbox_events`, `audit_log` |
| banking-service | `account` / `account_svc` | `accounts` (customer + GL), `journal_entries`, `ledger_postings`, `holds`, `external_transfers`, `idempotency_keys`, `outbox_events`, `processed_events`, `audit_log` |
| credit-service | `credit` / `lending_svc` | `card_applications`, `credit_scores`, `cards`, `card_accounts`, `card_transactions`, `billing_cycles`, `card_statements`, `card_payments`, `disputes`, `loan_applications`, `loans`, `loan_schedule`, `loan_repayments`, `idempotency_keys`, `outbox_events`, `processed_events`, `audit_log` |
| wallet-service | `wallet` / `wallet_svc` | `wallet_accounts`, `wallet_journal`, `wallet_postings`, `wallet_payments`, `wallet_refunds`, `bank_transfer_sagas`, `idempotency_keys`, `outbox_events`, `processed_events`, `audit_log` |
| commerce-service | `commerce` / `commerce_svc` | `products`, `carts`, `cart_items`, `coupons`, `orders`, `order_items`, `returns`, `idempotency_keys`, `outbox_events`, `processed_events` |
| notification-service | `notification` / `notification_svc` | `notifications`, `notification_preferences`, `recipient_contacts`, `sms_outbox`, `processed_events` |
| api-gateway | Redis only | `request_rate_limiter.{key}.tokens` / `.timestamp` buckets |

`recipient_contacts` in notification is a **local read model** built from `identity.customer.registered`
so notifications do not call identity synchronously.

---

## 6. Synchronous REST call map

External traffic always enters through the gateway. Internal calls use `/internal/v1/**` (never routed by
the gateway) with `X-Internal-Token`, or forward the caller's JWT where user context matters.

```mermaid
flowchart LR
    client["Client"] --> gw["api-gateway"]
    gw -->|"/api/v1/auth, users, customers, kyc, orgs, admin users/customers/kyc, jwks"| idn["identity"]
    gw -->|"/api/v1/accounts, transactions, transfers, journals, admin accounts/ledger"| cb["core-banking"]
    gw -->|"/api/v1/cards, card-applications, card-accounts, statements, disputes, loans, loan-applications, admin billing/cards/loans/disputes"| cr["credit"]
    gw -->|"/api/v1/wallets, customer/wallet, users/id/wallet, admin wallets"| wal["wallet"]
    gw -->|"/api/v1/notifications, admin notifications"| ntf["notification"]
    gw -->|"/api/v1/customer, merchant, health"| com["commerce"]

    gw -.->|"GET /.well-known/jwks.json"| idn
    cb & cr & wal & com & ntf -.->|"JWKS fetch + cache"| idn
    com -->|"POST /internal/v1/payments, refunds - X-Internal-Token + Idempotency-Key"| wal
    cr -->|"GET /internal/v1/customers/id - KYC status, income"| idn
    cb -->|"GET /internal/v1/customers/id/status"| idn
```

Rules:

- Route order matters: the wallet prefix `/api/v1/customer/wallet/**` is declared before the broad commerce
  prefix `/api/v1/customer/**`.
- The gateway retries only `GET` on 502/503/504 (2 retries, 50→200 ms backoff). Money-moving POSTs are never
  retried by infrastructure; clients retry with the **same** `Idempotency-Key`.
- Money movement between **core-banking and other services is asynchronous** (`banking.commands`) so a
  core-banking outage never leaves a half-applied transfer in another service.

---

## 7. Asynchronous Kafka flows

```mermaid
flowchart LR
    idn["identity"] --> T1["identity.events"]
    cb["core-banking"] --> T2["banking.events"]
    wal["wallet"] --> T3["banking.commands"]
    cr["credit"] --> T3
    cr --> T4["credit.events"]
    wal --> T5["wallet.events"]
    com["commerce"] --> T6["commerce.events"]

    T1 --> ntf["notification"]
    T1 --> cb2["core-banking<br/>customer status"]
    T1 --> cr2["credit<br/>KYC state"]
    T2 --> ntf
    T2 --> wal2["wallet<br/>saga replies"]
    T2 --> cr3["credit<br/>disbursement / debit replies"]
    T3 --> cb3["core-banking<br/>command handler"]
    T4 --> ntf
    T5 --> ntf
    T5 --> com2["commerce<br/>payment/refund status"]
    T6 --> ntf

    T1 & T2 & T3 & T4 & T5 & T6 -.->|"after 3 retries"| DLT["topic.DLT"]
```

| Topic | Producer | Consumers | Key | Notes |
|---|---|---|---|---|
| `identity.events` | identity | notification, core-banking, credit | userId | registration, KYC, customer status |
| `banking.events` | core-banking | notification, wallet, credit | accountId or sagaId/requestId | postings, reversals, saga replies |
| `banking.commands` | wallet, credit | core-banking | sagaId / requestId | wallet load/unload, credit disbursement/debit |
| `credit.events` | credit | notification | cardId / loanId | card lifecycle, statements, loans |
| `wallet.events` | wallet | notification, commerce | walletId | top-up, P2P, payments, refunds, freeze |
| `commerce.events` | commerce | notification | orderId | order lifecycle |
| `<topic>.DLT` | `DeadLetterPublishingRecoverer` | ops / replay | same as source | 30-day retention |

Every message uses the JSON envelope (`eventId`, `eventType`, `version`, `occurredAt`, `source`,
`correlationId`, `aggregateType`, `aggregateId`, `customerUserId`, `payload`). Producers write via the
**transactional outbox**; consumers are **idempotent** via `processed_events`.

---

## 8. Security architecture

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant G as api-gateway
    participant I as identity-service
    participant S as Domain service
    C->>G: POST /api/v1/auth/login
    G->>I: forward, no JWT needed
    I-->>C: access JWT RS256 15 min + opaque refresh token 7 days
    C->>G: GET /api/v1/accounts with Bearer JWT
    G->>G: verify signature via cached JWKS, exp, iss=finflow-identity
    G->>G: rate limit by sub, strip X-Internal-Token, add X-Correlation-Id
    G->>S: forward with Authorization + X-Correlation-Id
    S->>S: verify JWT again via JWKS, map permissions to authorities
    S->>S: hasAuthority accounts:read + ownership check
    S-->>C: 200 or 403 problem+json
    C->>G: POST /api/v1/auth/refresh with refresh token
    G->>I: forward
    I->>I: hash lookup, rotate, revoke family on reuse
    I-->>C: new access + new refresh token
```

| Control | Design |
|---|---|
| Authentication | RS256 access JWT (15 min) signed by identity; public keys at `GET /.well-known/jwks.json` (with `kid`) |
| Refresh | Opaque random token (7 days), stored as SHA-256 hash, one-time use; reuse of a rotated token revokes the whole family |
| Defence in depth | Gateway **and** each service validate the JWT (zero-trust between containers) |
| Authorization | Claims `roles` + `permissions` (`domain:action`); `@PreAuthorize("hasAuthority('accounts:write')")`; ownership enforced in service layer unless caller has `*:manage` |
| Service-to-service | `/internal/v1/**` with `X-Internal-Token` = env `INTERNAL_API_TOKEN`; gateway strips the header and never routes `/internal` |
| Edge protection | Redis token-bucket rate limit per `sub` (fallback peer IP), CORS allow-list from `CORS_ALLOWED_ORIGINS`, 1 MB body limit |
| Secrets | Env only, `.env` git-ignored, `application-prod.properties` has no defaults |
| Sensitive data | PAN stored as last4 + HMAC token (`CARD_PAN_HMAC_KEY`), CVV never stored, PIN BCrypt; logs masked |
| Audit | `audit_log` per service for money/security operations, includes `correlationId`, no PII values |

---

## 9. Observability

| Signal | Implementation |
|---|---|
| Metrics | Micrometer → `/actuator/prometheus` on all 7 services; Prometheus scrapes every 15 s (`infrastructure/prometheus/prometheus.yml`) |
| Dashboards | Grafana provisioned datasource + `infrastructure/grafana/dashboards/finflow-overview.json` (RED per service, JVM, circuit breakers) |
| Alerts | `infrastructure/prometheus/alerts.yml`: `ServiceDown`, `High5xxRate` (>5 %), `HighP95Latency` (>1 s), `CircuitBreakerOpen`, `JvmHeapPressure` (>90 %) |
| Logs | JSON-file driver; pattern includes `%X{correlationId}` and trace IDs; masking of secrets/PII |
| Tracing | `micrometer-tracing-bridge-brave` (trace/span IDs in MDC); correlation ID propagated over REST and Kafka headers |
| Health | `/actuator/health` used by compose healthchecks (liveness/readiness groups in Kubernetes) |

Suggested business metrics: `finflow_outbox_pending`, `finflow_saga_pending_age_seconds`,
`finflow_transfers_total{result}`, DLT message count per topic.

---

## 10. Non-functional requirements

| NFR | Target (reference, not SLA) | Design mechanism |
|---|---|---|
| Availability | 99.9 % per service in a K8s deployment; compose is single-node dev | Stateless services, health checks, circuit breakers with fallbacks, Kafka decoupling |
| Consistency (within a service) | Strong, ACID | Single MySQL transaction per command; `SELECT … FOR UPDATE` on balances in ascending id order; `@Version` on aggregates |
| Consistency (across services) | Eventual, bounded by relay + consumer lag (seconds) | Outbox + idempotent consumers + sagas with compensation + timeout re-publish |
| Money integrity | Zero unbalanced journals | Σdebits = Σcredits checked before commit; postings immutable; reversals via new journal |
| Exactly-once *effect* | Duplicate requests/messages never double-post | Idempotency keys (HTTP) + `processed_events` (Kafka) + unique business references |
| Latency | p95 < 300 ms reads, < 800 ms money POSTs at nominal load | Indexed cursor pagination, no synchronous chains deeper than 2 hops |
| Scalability | Horizontal for stateless services | Kafka partitions (3 → more), consumer groups, Redis shared rate limit state, DB read replicas later |
| Durability | No acknowledged money movement lost | InnoDB + binlog, Kafka `acks=all` + idempotent producer, outbox retry |
| Security | OWASP ASVS-inspired controls | See section 8 |
| Recoverability | Replay from DLT; reconcile ledgers | DLT retention 30 d, reconciliation jobs, append-only ledgers |

### Consistency model summary

```mermaid
flowchart LR
    A["Command in service A<br/>ACID local tx"] --> B["outbox_events row<br/>same tx"]
    B --> C["Relay publishes<br/>at-least-once"]
    C --> D["Consumer in service B<br/>processed_events + side effect<br/>same tx"]
    D --> E["Reply event<br/>via B outbox"]
    E --> F["A finalises or compensates"]
```

---

## 11. Key architecture decisions

| Decision | Rationale |
|---|---|
| Consolidate four card services into credit-service | Card application, scoring, activation and PIN share one aggregate lifecycle; splitting caused distributed transactions with no scaling benefit |
| Duplicate small cross-cutting classes per service | Avoids a shared library that would couple release cycles |
| Choreographed sagas over Kafka for bank↔wallet and credit↔bank | Participants stay autonomous; commands topic makes intent explicit |
| Wallet has its own ledger | Wallet balances are e-money liabilities distinct from bank deposits; settlement GL accounts bridge both ledgers |
| One MySQL server, many schemas (dev) | Cheap locally; users/grants still enforce database-per-service; can split to separate instances without code change |

---

## 12. Compliance disclaimer (repeat)

FinFlow simulates rails (external clearing settles via a scheduler), card networks (authorization is an
internal call), credit bureaus (deterministic scoring) and KYC (manual review of uploaded files). It does not
implement a certified card vault, HSM key management, PCI DSS scope segmentation, AML/CFT transaction
monitoring, regulatory reporting, data residency controls, or disaster recovery across regions. See
[`../system-design/27-regulatory-considerations.md`](../system-design/27-regulatory-considerations.md).
