# notification-service

Event-driven customer notifications for the FinFlow digital banking platform.

| | |
|---|---|
| Port | `18084` |
| Package | `com.finflow.notification` |
| MySQL schema | `notification` (Flyway owned, `ddl-auto=validate`) |
| Consumes | `identity.events`, `banking.events`, `credit.events`, `wallet.events`, `commerce.events` |
| Produces | `<topic>.DLT` (dead letters only) |
| Channels | `EMAIL` (SMTP / Mailpit), `SMS` (**SIMULATED**), `IN_APP` (stored inbox) |

> Compliance disclaimer: the SMS gateway is simulated and email goes to Mailpit in local compose. Nothing here
> claims PCI DSS, RBI/PSD2 or production compliance.

## 1. Purpose

notification-service turns platform domain events into customer-facing messages. It:

- consumes every producer topic through **one generic envelope consumer**;
- maps `eventType` to a template (category, channels, subject, body) in a **template registry**;
- applies per-user **preferences** (mandatory SECURITY / TRANSACTION alerts can't be opted out of);
- resolves email/phone from a local `recipient_contacts` projection fed by identity events;
- delivers through EMAIL / SMS (simulated) / IN_APP with an at-least-once, **deduplicated** lifecycle:
  retry with exponential backoff, DEAD after max attempts, and an admin retry endpoint;
- serves the customer in-app inbox and preference APIs.

Notification failure never affects money or orders: producers don't wait on this service.

## 2. Event → template matrix

Recipient is always the envelope `customerUserId` (events without it are skipped but still marked processed).
Channels: **E** = EMAIL, **S** = SMS (simulated), **I** = IN_APP. Mandatory categories are in **bold**.

| Topic | Event type | Category | Channels | Subject (template) |
|---|---|---|---|---|
| identity.events | `identity.customer.registered` | ACCOUNT | E I | Welcome to FinFlow, {{fullName}} (also upserts email/phone contact) |
| identity.events | `identity.kyc.submitted` | ACCOUNT | E I | KYC documents received |
| identity.events | `identity.kyc.approved` | ACCOUNT | E S I | KYC approved |
| identity.events | `identity.kyc.rejected` | ACCOUNT | E I | KYC verification unsuccessful (reason) |
| identity.events | `identity.customer.status-changed` | **SECURITY** | E S I | Your FinFlow profile status changed |
| banking.events | `banking.account.opened` | ACCOUNT | E I | Your {{type}} account is open (account last 4 only) |
| banking.events | `banking.account.status-changed` | **SECURITY** | E S I | Bank account status changed |
| banking.events | `banking.transaction.posted` | **TRANSACTION** | E S I | {{direction}} alert: INR {{amount}} |
| banking.events | `banking.transaction.reversed` | **TRANSACTION** | E S I | Transaction reversed |
| banking.events | `banking.low-balance` | ACCOUNT | E S I | Low balance alert |
| banking.events | `banking.wallet-load.*`, `banking.wallet-unload.*`, `banking.credit-disbursement.*`, `banking.credit-debit.*` | — | none | Saga-internal replies: marked processed, no notification (customer hears via `wallet.bank-*` / `credit.loan.disbursed` / `credit.payment.received`) |
| credit.events | `credit.card.application-submitted` | CARD | E I | Credit card application received |
| credit.events | `credit.card.application-approved` | CARD | E S I | Credit card application approved |
| credit.events | `credit.card.application-rejected` | CARD | E I | Credit card application update |
| credit.events | `credit.card.issued` | CARD | E I | Your credit card has been issued (card last 4) |
| credit.events | `credit.card.activated` | **SECURITY** | E S I | Credit card activated |
| credit.events | `credit.card.blocked` | **SECURITY** | E S I | Credit card blocked |
| credit.events | `credit.card.pin-changed` | **SECURITY** | E S I | Card PIN changed |
| credit.events | `credit.card.transaction-posted` | **TRANSACTION** | E S I | Card spend: INR {{amount}} |
| credit.events | `credit.statement.generated` | CARD | E I | Your card statement is ready (total/minimum due, due date) |
| credit.events | `credit.payment.received` | **TRANSACTION** | E S I | Card payment received |
| credit.events | `credit.fee.charged` | **TRANSACTION** | E S I | Fee charged on your card |
| credit.events | `credit.dispute.opened` / `resolved` | CARD | E I | Dispute opened / resolved |
| credit.events | `credit.loan.applied` / `rejected` | LOAN | E I | Loan application received / update |
| credit.events | `credit.loan.approved` | LOAN | E S I | Loan approved |
| credit.events | `credit.loan.disbursed` | **TRANSACTION** | E S I | Loan disbursed |
| credit.events | `credit.loan.emi-paid` | **TRANSACTION** | E S I | EMI payment received |
| credit.events | `credit.loan.overdue` | LOAN | E S I | Loan EMI overdue |
| wallet.events | `wallet.created` | WALLET | E I | Your FinFlow wallet is ready |
| wallet.events | `wallet.topped-up`, `wallet.transfer.completed`, `wallet.payment.captured`, `wallet.refund.completed` | **TRANSACTION** | E S I | Wallet topped up / transfer completed / payment successful / refund received |
| wallet.events | `wallet.frozen` / `wallet.unfrozen` | **SECURITY** | E S I | Wallet frozen / unfrozen |
| wallet.events | `wallet.bank-load.completed\|failed`, `wallet.bank-unload.completed\|failed` | **TRANSACTION** | E S I | Bank↔wallet transfer completed / failed |
| commerce.events | `commerce.order.placed`, `paid`, `cancelled` | ORDER | E I | Order placed / payment received / cancelled |
| commerce.events | `commerce.order.refunded` | **TRANSACTION** | E I | Refund issued for order |
| commerce.events | `commerce.return.approved` | ORDER | E I | Return approved |

Unknown event types and unsupported `version`s are logged at DEBUG, marked processed and acknowledged.
The full templates live in `TemplateRegistry`. Placeholders are `{{field}}` or `{{field|default}}` from `payload`.

**Rendering safety:** values are masked by field name: `cardLast4` → last 4, `cardNumber`/`pan` → `XXXX1234`,
`accountNumber*` → `****1234`, `email` → `j***@d***.com`, `phone` → `********3210`. `otp`, `pin`, `cvv`, `password`
and `token` are rendered as `[redacted]`. Money fields are formatted with `BigDecimal` scale 2, `HALF_EVEN`.

### Channel planning rules

1. Start from the template's channels.
2. In a non-mandatory category, an opted-out `(channel, category)` is dropped (no fallback).
3. EMAIL with no email on file, or EMAIL disabled (`NOTIFICATION_EMAIL_ENABLED=false`), falls back to IN_APP.
   SMS with no phone on file, or SMS disabled, also falls back to IN_APP.
4. **SECURITY** and **TRANSACTION** ignore opt-outs, and `PUT /preferences` rejects disabling them (`400 MANDATORY_ALERT`).

## 3. Notification lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: EMAIL / SMS row created (next_attempt_at = now)
    [*] --> SENT: IN_APP row created (stored = delivered)
    PENDING --> SENT: channel accepted
    PENDING --> FAILED: attempt failed (attempts++, next_attempt_at = now + backoff)
    FAILED --> SENT: retry succeeded
    FAILED --> FAILED: retry failed, attempts < max
    FAILED --> DEAD: attempts >= notification.max-delivery-attempts
    PENDING --> DEAD: max-delivery-attempts = 1 and attempt failed
    DEAD --> PENDING: POST /api/v1/admin/notifications/{id}/retry (attempts reset)
    SENT --> [*]
```

- Backoff: `retry-backoff-seconds × 2^(attempt-1)`, capped at `max-backoff-seconds` (defaults: 30 s base, 30 min cap, 5 attempts).
- First delivery runs right after the ingestion transaction commits. `NotificationRetryJob` (every `retry-poll-ms`)
  picks up any due `PENDING`/`FAILED` row, including rows whose immediate dispatch never ran because of a crash.
- Concurrency: a dispatcher **claims** a row by moving `next_attempt_at` forward (a lease) under `@Version`
  optimistic locking, so two instances can't both send the same row.

## 4. Reliability

| Concern | Mechanism |
|---|---|
| Kafka redelivery / producer duplicates | `processed_events (event_id, consumer)` PK inserted in **the same transaction** as notification rows; a duplicate is skipped |
| Concurrent duplicates | the second insert fails on the PK, the transaction rolls back, and Kafka retries and then takes the duplicate path |
| One row per channel | `notifications.dedupe_key = <eventId>:<channel>` UNIQUE |
| Poison messages | `DefaultErrorHandler` with exponential backoff (3 retries, 1 s ×2), then `DeadLetterPublishingRecoverer` → `<topic>.DLT`. Malformed JSON or a missing `eventId`/`eventType` skips retries |
| Delivery failures | Recorded on the row (FAILED/DEAD) and never thrown back to Kafka, so they don't cause topic redelivery |
| SMS duplicate on crash between send and mark | `MockSmsProvider` checks `sms_outbox` by notification id before recording |

The listener is acknowledged per record (`ack-mode=record`) after the ingestion transaction commits.

## 5. REST API

All endpoints need `Authorization: Bearer <access JWT>` (RS256, verified via identity JWKS). The user is
always the JWT `sub`; client-supplied user ids are never trusted. Errors are RFC 7807 `application/problem+json`
with `type, title, status, detail, code, correlationId, errors[]`. `X-Correlation-Id` is echoed on every response.

| Method | Path | Permission | Description |
|---|---|---|---|
| GET | `/api/v1/notifications?limit=20&cursor=&unread=false` | `notifications:read` | In-app inbox, newest first, cursor pagination `{items,nextCursor,hasMore}` |
| GET | `/api/v1/notifications/unread-count` | `notifications:read` | `{ "unreadCount": n }` |
| POST | `/api/v1/notifications/{id}/read` | `notifications:write` | Mark one as read (404 if not yours) |
| POST | `/api/v1/notifications/read-all` | `notifications:write` | Mark all as read |
| GET | `/api/v1/notifications/preferences` | `notifications:read` | Full channel × category matrix with `enabled`, `mandatory` |
| PUT | `/api/v1/notifications/preferences` | `notifications:write` | `{ "preferences": [ {channel, category, enabled} ] }` |
| GET | `/api/v1/admin/notifications?status=DEAD&limit=&cursor=` | `admin:all` | Operator view (metadata only, no body) |
| POST | `/api/v1/admin/notifications/{id}/retry` | `admin:all` | DEAD → PENDING and immediate attempt (`409 NOTIFICATION_NOT_DEAD` otherwise); audited |

Public: `/actuator/health/**`, `/actuator/info`, `/actuator/prometheus`, `/v3/api-docs`, `/swagger-ui.html`.

Cursor = Base64URL(`"<createdAt epochMillis>:<id>"`), ordered by `(created_at DESC, id DESC)`. `limit` is capped at 100.

## 6. Configuration

| Env var | Property | Default (dev) | Notes |
|---|---|---|---|
| `DB_URL` | `spring.datasource.url` | `jdbc:mysql://127.0.0.1:3307/notification?createDatabaseIfNotExist=true` | |
| `DB_USERNAME` / `DB_PASSWORD` | datasource credentials | `root` / `root` | no default in `prod` |
| `KAFKA_BOOTSTRAP_SERVERS` | `spring.kafka.bootstrap-servers` | `localhost:9092` | compose: `kafka:29092` |
| `NOTIFICATION_KAFKA_ENABLED` | `notification.kafka-enabled` | `true` | starts/stops the listener container |
| `IDENTITY_JWKS_URL` | `identity.jwks-url` | `http://localhost:18081/.well-known/jwks.json` | |
| `MAIL_HOST` / `MAIL_PORT` | `spring.mail.host/port` | `localhost` / `1025` | Mailpit in compose |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | `spring.mail.username/password` | empty | |
| `MAIL_SMTP_AUTH` / `MAIL_SMTP_STARTTLS` | SMTP flags | `false` / `false` | `true` in `prod` |
| `MAIL_FROM` | `notification.email.from` | `no-reply@finflow.local` | |
| `NOTIFICATION_EMAIL_ENABLED` | `notification.email.enabled` | `true` | `false` makes EMAIL fall back to IN_APP |
| `NOTIFICATION_SMS_ENABLED` | `notification.sms.enabled` | `true` | simulated provider |
| `TRACING_SAMPLING_PROBABILITY` | `management.tracing.sampling.probability` | `0.1` | Brave |

Other tunables: `notification.max-delivery-attempts` (5), `retry-backoff-seconds` (30), `max-backoff-seconds` (1800),
`claim-lease-seconds` (60), `retry-batch-size` (50), `retry-poll-ms` (15000), `notification.dlt.*`.

`application-prod.properties` (profile `prod`) has no defaults for DB, Kafka, JWKS or SMTP secrets.
Log pattern includes `cid=%X{correlationId}` plus trace/span ids. The correlation id comes from the
`X-Correlation-Id` HTTP header, or for Kafka from the `X-Correlation-Id` header and then the envelope `correlationId`.

**Logging rules:** message bodies are never logged. Recipients are logged masked (`j***@d***.com`, `********3210`).

## 7. Run

```bash
# Infra from repo root (MySQL :3307, Kafka :9092, Mailpit UI :8025)
docker compose up -d mysql kafka

cd notification-service
source ../finflow-env.sh
mvn -B -s ../maven-settings.xml spring-boot:run
# Swagger: http://localhost:18084/swagger-ui.html
```

Docker:

```bash
docker build -t finflow/notification-service .
docker run --rm -p 18084:18084 -e DB_URL=... -e KAFKA_BOOTSTRAP_SERVERS=... finflow/notification-service
```

The image is multi-stage, runs as non-root uid `10001`, and has a `HEALTHCHECK` on `/actuator/health/liveness`.

> Upgrading from the pre-Flyway version (it used `ddl-auto=update`)? Drop the `notification` schema once so
> `V1__baseline.sql` can create the new tables.

Publish a test event:

```bash
docker exec -i kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic banking.events <<'EOF'
{"eventId":"5b0e...","eventType":"banking.transaction.posted","version":1,"occurredAt":"2026-12-18T09:00:00Z","source":"core-banking-service","correlationId":"c-1","aggregateType":"ACCOUNT","aggregateId":"ACC-1","customerUserId":42,"payload":{"transactionId":"T1","accountId":"ACC-1","type":"DEPOSIT","direction":"CREDIT","amount":250.00,"currency":"INR","balanceAfter":1250.00,"reference":"R1"}}
EOF
```

## 8. Test

```bash
mvn -B -s ../maven-settings.xml test      # unit + H2 slice tests
mvn -B -s ../maven-settings.xml verify    # + Testcontainers ITs (*IT, failsafe; skipped without Docker)
```

| Test | Covers |
|---|---|
| `TemplateRendererTest`, `TemplateRegistryTest` | rendering, defaults, masking, money format, every blueprint event type |
| `PreferenceServiceTest` | mandatory SECURITY/TRANSACTION, opt-outs, contact fallback, PUT validation |
| `NotificationRecordLifecycleTest` | PENDING→FAILED→DEAD, admin reset, IN_APP stored as SENT |
| `EventIngestionDedupeTest` | same event twice → one row per channel; unknown/internal/no-recipient events |
| `NotificationRetryToDeadTest` | real dispatcher: FAILED with backoff → DEAD → admin retry |
| `NotificationSecurityHttpTest` | 401/403 problem+json, ownership, cursor paging, preferences, admin |
| `NotificationKafkaRedeliveryIT` | MySQL + Kafka containers: duplicate delivery → one notification per channel and one SMTP send; malformed → `.DLT` |

Postman: `postman/notification-service.postman_collection.json` (set `accessToken`, `adminToken`).

## 9. High-level design

```mermaid
flowchart LR
    subgraph Producers
        ID[identity-service]
        CB[core-banking-service]
        CR[credit-service]
        WA[wallet-service]
        CO[commerce-service]
    end
    subgraph Kafka
        T1[(identity.events)]
        T2[(banking.events)]
        T3[(credit.events)]
        T4[(wallet.events)]
        T5[(commerce.events)]
        DLT[(topic.DLT)]
    end
    ID --> T1
    CB --> T2
    CR --> T3
    WA --> T4
    CO --> T5
    T1 & T2 & T3 & T4 & T5 --> NS[notification-service]
    NS -. poison .-> DLT
    NS --> DB[(MySQL notification)]
    NS --> SMTP[SMTP / Mailpit]
    NS --> SMS[MockSmsProvider - SIMULATED]
    GW[api-gateway] -->|JWT| NS
    NS -->|JWKS| ID
```

## 10. Low-level design

### Components

```mermaid
flowchart TB
    L[EnvelopeEventListener<br/>String JSON, MDC correlationId] --> I[EventIngestionService<br/>@Transactional]
    I --> PE[(processed_events)]
    I --> CS[ContactService] --> RC[(recipient_contacts)]
    I --> TR[TemplateRegistry]
    I --> RD[TemplateRenderer<br/>masking]
    I --> PS[PreferenceService<br/>planChannels] --> NP[(notification_preferences)]
    I --> N[(notifications)]
    L -->|after commit| D[NotificationDispatcher<br/>claim → send → SENT/FAILED/DEAD]
    J[NotificationRetryJob @Scheduled] --> D
    D --> E[EmailChannelSender<br/>JavaMailSender]
    D --> S[MockSmsProvider] --> SO[(sms_outbox)]
    D --> A[InAppChannelSender]
    D --> N
    EH[DefaultErrorHandler + DeadLetterPublishingRecoverer] -.-> L
    C1[NotificationController] --> IB[InboxService] --> N
    C1 --> PS
    C2[AdminNotificationController] --> AS[AdminNotificationService] --> D
    AS --> AL[(audit_log)]
```

### ER diagram

```mermaid
erDiagram
    notifications {
        BIGINT id PK
        VARCHAR event_id
        VARCHAR event_type
        VARCHAR category
        VARCHAR channel
        BIGINT customer_user_id
        VARCHAR dedupe_key UK "eventId:channel"
        VARCHAR subject
        VARCHAR body
        VARCHAR status "PENDING|SENT|FAILED|DEAD"
        INT attempts
        VARCHAR last_error
        DATETIME next_attempt_at
        DATETIME sent_at
        DATETIME read_at
        VARCHAR correlation_id
        VARCHAR source_topic
        DATETIME created_at
        DATETIME updated_at
        BIGINT version
    }
    processed_events {
        VARCHAR event_id PK
        VARCHAR consumer PK
        VARCHAR event_type
        VARCHAR topic
        DATETIME processed_at
    }
    recipient_contacts {
        BIGINT customer_user_id PK
        VARCHAR email
        VARCHAR phone
        VARCHAR full_name
        DATETIME updated_at
    }
    notification_preferences {
        BIGINT id PK
        BIGINT customer_user_id
        VARCHAR channel
        VARCHAR category
        BOOLEAN enabled
        DATETIME updated_at
    }
    sms_outbox {
        BIGINT id PK
        BIGINT notification_id FK
        BIGINT customer_user_id
        VARCHAR phone_masked
        VARCHAR message
        VARCHAR provider "MOCK_SMS"
        VARCHAR provider_message_id
        VARCHAR status "SIMULATED_SENT"
        DATETIME created_at
    }
    audit_log {
        BIGINT id PK
        BIGINT actor_user_id
        VARCHAR action
        VARCHAR resource
        VARCHAR result
        VARCHAR correlation_id
        DATETIME created_at
    }
    processed_events ||--o{ notifications : "event_id (logical)"
    recipient_contacts ||--o{ notifications : "customer_user_id (logical)"
    recipient_contacts ||--o{ notification_preferences : "customer_user_id (logical)"
    notifications ||--o| sms_outbox : "notification_id"
```

## 11. Limitations

- **SMS is mocked.** `MockSmsProvider` writes to `sms_outbox` (masked number only) and logs `SIMULATED SMS`. Nothing reaches a carrier.
- Phone numbers only arrive if identity events carry `phone`/`mobileNumber` (on `identity.customer.registered` or the
  optional `identity.profile.updated`). The blueprint's registered payload has only `email`, so SMS falls back to IN_APP until a phone is known.
- Payload fields for credit/wallet/commerce events beyond the blueprint are read best-effort; missing fields render
  their default or `-`.
- Email is plain text (no HTML templates or localisation). Templates are in code, not editable at runtime.
- Delivery is at-least-once. A crash after the SMTP server accepts a message but before the row is marked SENT can
  resend that email after the claim lease expires.
- Only the envelope `customerUserId` is notified (for example, a P2P counterparty only gets notified if the producer emits a separate event for them).
- No push notifications (FCM/APNs) and no digest/quiet hours.
