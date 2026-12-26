# FinFlow Digital Banking Platform — Low-Level Design (LLD)

> Target low-level design, not a binding contract for current code. For implemented behavior, use
> [`../ARCHITECTURE.md`](../ARCHITECTURE.md), [`../DATABASE_DESIGN.md`](../DATABASE_DESIGN.md), and the
> service source/READMEs. Intended platform design: [`PLATFORM_DESIGN_REFERENCE.md`](PLATFORM_DESIGN_REFERENCE.md).
> Class names below are design names and may differ from implementation.

> Compliance: rails, card networks, bureau and KYC vendors are simulated. No PCI DSS or regulatory claim.

## Contents

1. [Common building blocks](#1-common-building-blocks)
2. [api-gateway](#2-api-gateway)
3. [identity-service](#3-identity-service)
4. [core-banking-service](#4-core-banking-service)
5. [credit-service](#5-credit-service)
6. [wallet-service](#6-wallet-service)
7. [commerce-service](#7-commerce-service)
8. [notification-service](#8-notification-service)

---

## 1. Common building blocks

Every JVM service uses the same layered package layout (`com.finflow.<svc>`):

```mermaid
flowchart TB
    web["web<br/>@RestController, DTO records, ProblemDetail handler"]
    sec["security<br/>JwtAuthFilter, JwksKeyResolver, InternalTokenFilter, CurrentUser"]
    app["application<br/>@Service use cases, @Transactional boundaries"]
    dom["domain<br/>entities, value objects, invariants"]
    infra["infrastructure<br/>JPA repositories, Kafka, REST clients"]
    common["common<br/>CorrelationIdFilter, IdempotencyService, OutboxRelay, InboxGuard, Masking, CursorCodec, AuditLogger"]
    web --> sec
    web --> app
    app --> dom
    app --> infra
    app --> common
    infra --> dom
```

Cross-cutting classes are duplicated per service (no shared jar) to keep deployments independent.

### 1.1 Transactional outbox relay

Table `outbox_events(id, topic, message_key, event_type, aggregate_type, aggregate_id, correlation_id,
payload, status, attempts, last_error, next_attempt_at, created_at, published_at)`.

```mermaid
stateDiagram-v2
    [*] --> PENDING: business tx commits with outbox row
    PENDING --> PUBLISHING: OutboxRelay polls every finflow.outbox.poll-ms, SELECT FOR UPDATE SKIP LOCKED
    PUBLISHING --> PUBLISHED: broker ack, acks=all
    PUBLISHING --> PENDING: send error, attempts++, next_attempt_at = now + backoff
    PENDING --> FAILED: attempts >= max attempts
    FAILED --> PENDING: admin replay
    PUBLISHED --> [*]: purged after retention
```

Relay algorithm (`OutboxRelay.publishBatch()`):

1. In a short tx: `SELECT ... FROM outbox_events WHERE status='PENDING' AND next_attempt_at <= now() ORDER BY created_at LIMIT 100 FOR UPDATE SKIP LOCKED`.
2. For each row: `kafkaTemplate.send(topic, message_key, envelope)` with headers `X-Correlation-Id`, `eventType`; wait for the future (bounded timeout).
3. Success → `status=PUBLISHED, published_at=now`. Failure → `attempts+1`, exponential backoff (`min(2^attempts × 1 s, 5 min)`), `FAILED` at max attempts + metric.
4. Producer: `enable.idempotence=true`, `acks=all`. Ordering per aggregate holds because rows are read in `created_at` order and keyed by aggregate id.

Delivery is **at-least-once**: a crash after send but before `PUBLISHED` republishes, which the idempotent consumer absorbs.

### 1.2 Idempotent consumer (inbox)

```mermaid
stateDiagram-v2
    [*] --> Received
    Received --> Ignored: unknown eventType or newer major version
    Received --> CheckInbox: begin tx
    CheckInbox --> Skipped: eventId already in processed_events
    CheckInbox --> Applying: insert processed_events row
    Applying --> Committed: side effect + outbox replies, commit
    Applying --> RetryWait: exception, rollback
    RetryWait --> CheckInbox: DefaultErrorHandler backoff, up to 3 retries
    RetryWait --> DeadLettered: retries exhausted
    DeadLettered --> [*]: DeadLetterPublishingRecoverer to topic.DLT
    Skipped --> [*]: ack offset
    Ignored --> [*]: ack offset
    Committed --> [*]: ack offset
```

`processed_events(event_id PK, consumer, processed_at)`. The insert and the business change share one DB
transaction, so a duplicate insert (PK violation) means the effect already happened. Non-retryable errors
(`DeserializationException`, `ValidationException`) go straight to the DLT.

### 1.3 Idempotency key algorithm (HTTP)

```mermaid
flowchart TD
    A["POST with Idempotency-Key"] --> B{"key present and at most 64 chars?"}
    B -->|no| E400["400 IDEMPOTENCY_KEY_REQUIRED"]
    B -->|yes| C["hash = SHA-256 of canonical method + path + body"]
    C --> D["INSERT idempotency_keys caller, key, hash, status NULL"]
    D -->|unique violation| F["SELECT existing row"]
    F --> G{"request_hash equal?"}
    G -->|no| E409["409 IDEMPOTENCY_KEY_REUSED"]
    G -->|yes| H{"response_status stored?"}
    H -->|yes| R["replay stored status + body, header Idempotent-Replayed: true"]
    H -->|no| P["409 IDEMPOTENCY_REQUEST_IN_PROGRESS, retry later"]
    D -->|inserted| X["execute business logic in same tx"]
    X --> Y["store response_status + response_body"]
    Y --> Z["commit and return"]
```

Notes: `caller` = JWT `sub` (or `svc:<name>` for internal calls); unique `(caller, idempotency_key)`.
4xx validation failures are stored (deterministic); 5xx are not stored, so the row is deleted on rollback and
the client may retry. Rows expire after 24 h via a cleanup job.

### 1.4 Cursor pagination algorithm

```mermaid
flowchart TD
    A["GET list?limit=20&cursor=c"] --> B["limit = clamp 1..100, default 20"]
    B --> C{"cursor present?"}
    C -->|no| Q1["WHERE owner = ? ORDER BY created_at DESC, id DESC LIMIT limit+1"]
    C -->|yes| D["decode Base64URL to createdAtMillis:id, 400 on bad cursor"]
    D --> Q2["WHERE owner = ? AND created_at < ts OR created_at = ts AND id < id ORDER BY created_at DESC, id DESC LIMIT limit+1"]
    Q1 --> E["rows"]
    Q2 --> E
    E --> F{"rows > limit?"}
    F -->|yes| G["hasMore = true, drop extra row, nextCursor = encode last row"]
    F -->|no| H["hasMore = false, nextCursor = null"]
```

Backed by composite indexes such as `(account_id, created_at, id)`. Response shape:
`{ "items": [...], "nextCursor": "...|null", "hasMore": bool }`.

### 1.5 Error model

RFC 7807 `application/problem+json`: `type`, `title`, `status`, `detail`, `code` (for example
`INSUFFICIENT_FUNDS`, `ACCOUNT_FROZEN`, `LIMIT_EXCEEDED`, `IDEMPOTENCY_KEY_REUSED`), `correlationId`, `errors[]`.

---

## 2. api-gateway

```mermaid
flowchart LR
    req["Inbound request"] --> cors["CorsWebFilter<br/>allow-list CORS_ALLOWED_ORIGINS"]
    cors --> corr["CorrelationIdGlobalFilter<br/>generate or echo X-Correlation-Id"]
    corr --> jwt["JwtAuthenticationFilter<br/>ReactiveJwtDecoder via JWKS"]
    jwt --> strip["RemoveRequestHeader X-Internal-Token"]
    strip --> size["RequestSize 1MB"]
    size --> rl["RequestRateLimiter<br/>rateLimitKeyResolver: sub or IP<br/>RedisRateLimiter"]
    rl --> route["RouteLocator<br/>path predicates"]
    route --> cbk["CircuitBreaker per route<br/>fallback /fallback/svc"]
    cbk --> retry["Retry GET only on 502/503/504"]
    retry --> down["Downstream service"]
```

No database. Public (unauthenticated) paths: `/api/v1/auth/register`, `/api/v1/auth/login`,
`/api/v1/auth/refresh`, `/.well-known/jwks.json`, `/actuator/health`. Fallback controller returns
`503 problem+json` with code `SERVICE_UNAVAILABLE` and the correlation ID.

---

## 3. identity-service

### Components

```mermaid
flowchart TB
    AuthController --> AuthService
    AuthService --> PasswordEncoder["BCryptPasswordEncoder"]
    AuthService --> TokenService
    TokenService --> JwtSigner["JwtSigner RS256 JJWT"]
    TokenService --> RefreshTokenRepository
    JwksController --> KeyStoreProvider
    JwtSigner --> KeyStoreProvider
    CustomerController --> CustomerProfileService
    KycController --> KycService
    KycService --> DocumentStorage["DocumentStorage<br/>/data/documents volume"]
    AdminKycController --> KycService
    OrgController --> OrganisationService
    CustomerProfileService & KycService & AuthService --> OutboxWriter
    CustomerProfileService & KycService & AuthService --> AuditLogger
    InternalCustomerController --> CustomerProfileService
```

### ER

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    USERS ||--o{ REFRESH_TOKENS : owns
    USERS ||--|| CUSTOMER_PROFILES : has
    USERS ||--o{ KYC_SUBMISSIONS : submits
    KYC_SUBMISSIONS ||--o{ KYC_DOCUMENTS : contains
    ORGANISATIONS ||--o{ ORG_MEMBERSHIPS : has
    USERS ||--o{ ORG_MEMBERSHIPS : joins
    USERS {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar status
        bigint version
        datetime created_at
    }
    USER_ROLES {
        bigint user_id FK
        varchar role
    }
    REFRESH_TOKENS {
        bigint id PK
        bigint user_id FK
        char token_hash UK
        varchar family_id
        varchar status
        datetime expires_at
        bigint replaced_by
    }
    CUSTOMER_PROFILES {
        bigint user_id PK
        varchar full_name
        date date_of_birth
        varchar phone_masked
        decimal annual_income
        varchar customer_status
        varchar kyc_status
    }
    KYC_SUBMISSIONS {
        bigint id PK
        bigint user_id FK
        varchar status
        varchar reviewer
        varchar rejection_reason
        datetime submitted_at
    }
    KYC_DOCUMENTS {
        bigint id PK
        bigint submission_id FK
        varchar doc_type
        varchar doc_number_hash
        varchar storage_path
        char sha256
    }
    ORGANISATIONS {
        bigint id PK
        varchar name
        varchar status
    }
    ORG_MEMBERSHIPS {
        bigint org_id FK
        bigint user_id FK
        varchar org_role
    }
```

Customer status lifecycle: `REGISTERED → KYC_PENDING → ACTIVE` (or `KYC_REJECTED`), `ACTIVE ↔ SUSPENDED`, `CLOSED`.

### Sequence — customer onboarding and KYC

```mermaid
sequenceDiagram
    autonumber
    actor Cust as Customer
    participant GW as api-gateway
    participant ID as identity-service
    participant DB as identity DB
    participant K as Kafka
    participant NT as notification-service
    actor Emp as Bank employee
    Cust->>GW: POST /api/v1/auth/register email, password, fullName
    GW->>ID: forward, public route
    ID->>DB: INSERT users, customer_profiles status REGISTERED, role CUSTOMER, outbox identity.customer.registered
    ID-->>Cust: 201 userId
    ID-)K: relay identity.customer.registered
    K-)NT: welcome email, store recipient_contacts
    Cust->>GW: POST /api/v1/auth/login
    GW->>ID: forward
    ID-->>Cust: access JWT + refresh token
    Cust->>GW: POST /api/v1/kyc/submissions multipart docs, Bearer JWT
    GW->>ID: forward
    ID->>ID: validate type, size, sha256, store file, hash doc number
    ID->>DB: INSERT kyc_submissions SUBMITTED, status KYC_PENDING, outbox identity.kyc.submitted
    ID-->>Cust: 202 submissionId
    Emp->>GW: POST /api/v1/admin/kyc/id/approve, kyc:review
    GW->>ID: forward
    ID->>DB: UPDATE submission APPROVED, customer_status ACTIVE, audit_log, outbox identity.kyc.approved + identity.customer.status-changed
    ID-->>Emp: 200
    ID-)K: relay events
    K-)NT: KYC approved email and in-app
    Note over K: core-banking and credit also consume status-changed to allow account opening and card applications
```

---

## 4. core-banking-service

### Components

```mermaid
flowchart TB
    AccountController --> AccountService
    TransferController --> TransferService
    TransactionController --> TransactionQueryService
    StatementController --> StatementService
    AdminLedgerController --> JournalService
    AccountService --> AccountNumberGenerator["AccountNumberGenerator<br/>prefix + Luhn"]
    TransferService --> IdempotencyService
    TransferService --> LimitService
    TransferService --> JournalService
    JournalService --> BalanceLocker["BalanceLocker<br/>FOR UPDATE ascending id"]
    JournalService --> LedgerPostingRepository
    ExternalSettlementScheduler --> ExternalTransferRepository
    ExternalSettlementScheduler --> JournalService
    BankingCommandListener["BankingCommandListener<br/>banking.commands"] --> InboxGuard
    BankingCommandListener --> WalletSettlementHandler
    BankingCommandListener --> CreditSettlementHandler
    WalletSettlementHandler & CreditSettlementHandler --> JournalService
    IdentityEventListener --> AccountService
    JournalService --> OutboxWriter
    JournalService --> AuditLogger
```

### ER

```mermaid
erDiagram
    ACCOUNTS ||--o{ LEDGER_POSTINGS : receives
    JOURNAL_ENTRIES ||--|{ LEDGER_POSTINGS : "has 2 or more"
    JOURNAL_ENTRIES |o--o| JOURNAL_ENTRIES : reverses
    ACCOUNTS ||--o{ HOLDS : has
    JOURNAL_ENTRIES ||--o| EXTERNAL_TRANSFERS : backs
    ACCOUNTS {
        bigint id PK
        varchar account_number UK
        bigint customer_user_id
        varchar type
        varchar gl_code
        char currency
        varchar status
        decimal ledger_balance
        decimal available_balance
        decimal minimum_balance
        decimal overdraft_limit
        decimal daily_withdrawal_limit
        decimal daily_transfer_limit
        bigint version
    }
    JOURNAL_ENTRIES {
        varchar id PK
        varchar type
        varchar reference
        varchar idempotency_key
        varchar status
        varchar reversal_of FK
        varchar created_by
        varchar correlation_id
        datetime created_at
    }
    LEDGER_POSTINGS {
        bigint id PK
        varchar journal_id FK
        bigint account_id FK
        varchar direction
        decimal amount
        decimal balance_after
        datetime created_at
    }
    HOLDS {
        bigint id PK
        bigint account_id FK
        decimal amount
        varchar reason
        varchar status
        datetime expires_at
    }
    EXTERNAL_TRANSFERS {
        bigint id PK
        varchar journal_id FK
        varchar beneficiary_ifsc
        varchar beneficiary_account_masked
        decimal amount
        varchar status
        varchar reversal_journal_id
        datetime settle_after
    }
    IDEMPOTENCY_KEYS {
        bigint id PK
        varchar caller
        varchar idempotency_key
        char request_hash
        int response_status
        text response_body
    }
```

GL accounts (type `GL`, prefix `90`): `CASH_VAULT`, `EXTERNAL_CLEARING`, `WALLET_SETTLEMENT`,
`CARD_SETTLEMENT`, `LOAN_DISBURSEMENT`, `LOAN_REPAYMENT`, `INTEREST_EXPENSE`, `FEE_INCOME`.

### Sequence — account opening

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant GW as api-gateway
    participant CB as core-banking
    participant DB as core_banking DB
    participant K as Kafka
    C->>GW: POST /api/v1/accounts type SAVINGS, Idempotency-Key
    GW->>CB: forward JWT
    CB->>CB: hasAuthority accounts:write
    CB->>DB: read local customer status projection from identity.events
    alt customer not ACTIVE
        CB-->>C: 422 CUSTOMER_NOT_ACTIVE
    else active
        CB->>CB: generate number prefix 50 + 9 digits + Luhn digit
        CB->>DB: INSERT accounts ACTIVE, balances 0, limits from product config
        CB->>DB: INSERT outbox banking.account.opened accountNumberMasked, audit_log
        CB-->>C: 201 accountId, masked number
        CB-)K: relay banking.account.opened
    end
```

### Sequence — internal transfer with idempotency, double entry and locking

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant TS as TransferService
    participant IS as IdempotencyService
    participant LS as LimitService
    participant JS as JournalService
    participant DB as core_banking DB
    C->>TS: POST /api/v1/transfers/internal from, to, amount, Idempotency-Key
    TS->>IS: begin caller, key, requestHash
    alt replay with same hash
        IS-->>C: stored 201 response
    else key reused with different body
        IS-->>C: 409 IDEMPOTENCY_KEY_REUSED
    else new key
        TS->>DB: BEGIN
        TS->>DB: SELECT accounts WHERE id IN min, max ORDER BY id FOR UPDATE
        TS->>TS: ownership of source, both ACTIVE, same currency, amount > 0 scale 2
        TS->>LS: sum today postings Asia/Kolkata for TRANSFER
        LS-->>TS: within daily_transfer_limit
        TS->>TS: available_balance - amount >= minimum_balance
        TS->>JS: post journal TRANSFER
        JS->>JS: assert sum debits equals sum credits
        JS->>DB: INSERT journal_entries POSTED
        JS->>DB: INSERT ledger_postings DEBIT source, CREDIT target with balance_after
        JS->>DB: UPDATE accounts balances, version++
        JS->>DB: INSERT outbox banking.transaction.posted x2, audit_log
        TS->>IS: store 201 response body
        TS->>DB: COMMIT
        TS-->>C: 201 transactionId
    end
```

Both account rows are locked in **ascending id order** regardless of direction, so A→B and B→A cannot
deadlock. If a deadlock still occurs (MySQL error 1213), the whole tx is retried up to 3 times.

### Sequence — external transfer with settlement and auto-reversal

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant CB as core-banking
    participant DB as core_banking DB
    participant SCH as ExternalSettlementScheduler
    participant RAIL as Simulated rail
    participant K as Kafka
    C->>CB: POST /api/v1/transfers/external ifsc, account, amount, Idempotency-Key
    CB->>DB: lock source FOR UPDATE, check limits and funds
    CB->>DB: journal EXTERNAL_TRANSFER DEBIT customer, CREDIT EXTERNAL_CLEARING
    CB->>DB: INSERT external_transfers PENDING settle_after now+N, outbox banking.transaction.posted
    CB-->>C: 202 PENDING transferId
    loop every 30 s
        SCH->>DB: SELECT PENDING WHERE settle_after <= now FOR UPDATE SKIP LOCKED
        SCH->>RAIL: submit, deterministic outcome by rule
        alt settled
            SCH->>DB: status SETTLED, journal DEBIT EXTERNAL_CLEARING, CREDIT CASH_VAULT nostro
        else failed
            SCH->>DB: reversing journal DEBIT EXTERNAL_CLEARING, CREDIT customer, reversal_of original
            SCH->>DB: original journal REVERSED, external_transfers FAILED, outbox banking.transaction.reversed
        end
    end
    SCH-)K: relay events
```

### Statement generation (account)

`GET /api/v1/accounts/{id}/statements?from&to&format=json|csv`: opening balance = `balance_after` of the last
posting before `from` (or 0), rows = postings in range ordered `(created_at, id)`, closing = last
`balance_after`. Verified invariant: `opening + credits − debits = closing`.

---

## 5. credit-service

### Components

```mermaid
flowchart TB
    CardApplicationController --> CardApplicationService
    CardApplicationService --> ScoringEngine["ScoringEngine<br/>simulated bureau"]
    CardApplicationService --> CardIssuanceService
    CardIssuanceService --> PanTokenizer["PanTokenizer<br/>HMAC-SHA256 CARD_PAN_HMAC_KEY"]
    CardController --> CardLifecycleService["CardLifecycleService<br/>activate, PIN, block"]
    CardLifecycleService --> PinHasher["BCrypt PIN hasher"]
    AuthorizationController["InternalAuthorizationController<br/>/internal/v1/cards/authorize"] --> CardAuthorizationService
    CardAuthorizationService --> CardTransactionRepository
    BillingScheduler --> StatementService
    StatementService --> InterestCalculator
    StatementService --> LateFeePolicy
    CardPaymentService --> OutboxWriter
    LoanController --> LoanService
    LoanService --> EligibilityPolicy
    LoanService --> EmiCalculator["EmiCalculator<br/>MathContext.DECIMAL128"]
    LoanService --> AmortizationScheduleBuilder
    OverdueScheduler --> LoanService
    BankingEventListener["BankingEventListener<br/>banking.events replies"] --> InboxGuard
    BankingEventListener --> CardPaymentService
    BankingEventListener --> LoanService
    DisputeController --> DisputeService
```

### ER

```mermaid
erDiagram
    CARD_APPLICATIONS ||--o| CREDIT_SCORES : scored_by
    CARD_APPLICATIONS ||--o| CARD_ACCOUNTS : results_in
    CARD_ACCOUNTS ||--|{ CARDS : has
    CARD_ACCOUNTS ||--o{ CARD_TRANSACTIONS : records
    CARD_ACCOUNTS ||--o{ CARD_STATEMENTS : billed
    CARD_ACCOUNTS ||--o{ CARD_PAYMENTS : paid_by
    CARD_TRANSACTIONS ||--o{ DISPUTES : disputed
    LOAN_APPLICATIONS ||--o| LOANS : approved_as
    LOANS ||--|{ LOAN_SCHEDULE : amortized
    LOANS ||--o{ LOAN_REPAYMENTS : repaid_by
    CARD_APPLICATIONS {
        bigint id PK
        bigint customer_user_id
        decimal declared_income
        decimal monthly_obligations
        varchar status
        datetime created_at
    }
    CREDIT_SCORES {
        bigint id PK
        bigint application_id FK
        int score
        varchar band
        decimal suggested_limit
    }
    CARD_ACCOUNTS {
        bigint id PK
        bigint customer_user_id
        decimal credit_limit
        decimal available_credit
        decimal outstanding
        decimal billed
        decimal unbilled
        int cycle_day
        decimal apr
        varchar status
        bigint version
    }
    CARDS {
        bigint id PK
        bigint card_account_id FK
        char last4
        char pan_token UK
        varchar pin_hash
        int pin_attempts
        varchar status
        date expiry
    }
    CARD_TRANSACTIONS {
        bigint id PK
        bigint card_account_id FK
        varchar type
        decimal amount
        varchar merchant_reference UK
        varchar status
        bigint statement_id
        datetime created_at
    }
    CARD_STATEMENTS {
        bigint id PK
        bigint card_account_id FK
        date period_start
        date period_end
        decimal previous_balance
        decimal total_due
        decimal minimum_due
        decimal paid_amount
        date due_date
        varchar status
    }
    CARD_PAYMENTS {
        varchar request_id PK
        bigint card_account_id FK
        bigint source_account_id
        decimal amount
        varchar status
    }
    DISPUTES {
        bigint id PK
        bigint transaction_id FK
        varchar status
        varchar reason
    }
    LOAN_APPLICATIONS {
        bigint id PK
        bigint customer_user_id
        decimal principal
        int tenure_months
        int score
        decimal foir
        varchar status
    }
    LOANS {
        bigint id PK
        bigint application_id FK
        decimal principal
        decimal annual_rate
        int tenure_months
        decimal emi
        decimal outstanding_principal
        bigint disbursement_account_id
        varchar status
        bigint version
    }
    LOAN_SCHEDULE {
        bigint loan_id FK
        int installment_no
        date due_date
        decimal emi
        decimal principal_component
        decimal interest_component
        decimal closing_principal
        varchar status
    }
    LOAN_REPAYMENTS {
        varchar request_id PK
        bigint loan_id FK
        decimal amount
        varchar status
    }
```

### Sequence — card application → scoring → issuance → activation → PIN

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant CR as credit-service
    participant SE as ScoringEngine
    participant ID as identity internal API
    participant DB as credit DB
    participant K as Kafka
    C->>CR: POST /api/v1/card-applications income, obligations, Idempotency-Key
    CR->>ID: GET /internal/v1/customers/id, X-Internal-Token
    ID-->>CR: kycStatus APPROVED, dateOfBirth
    CR->>DB: INSERT card_applications SUBMITTED, outbox credit.card.application-submitted
    CR->>SE: score income, obligations, age, kyc
    SE-->>CR: score, band, suggested limit
    alt score >= approve threshold
        CR->>DB: APPROVED, CREDIT_SCORES row, outbox credit.card.application-approved
        CR->>CR: generate PAN in memory, Luhn valid test BIN
        CR->>DB: CARD_ACCOUNTS ISSUED limit tier, CARDS last4 + pan_token HMAC, no CVV stored
        CR->>DB: outbox credit.card.issued cardLast4 only
    else manual band
        CR->>DB: MANUAL_REVIEW, employee decides later with cards:manage
    else low score
        CR->>DB: REJECTED, outbox credit.card.application-rejected
    end
    CR-->>C: 201 application status
    C->>CR: POST /api/v1/cards/id/activate last4, expiry, OTP
    CR->>DB: card ACTIVE, account ACTIVE, outbox credit.card.activated
    C->>CR: PUT /api/v1/cards/id/pin newPin
    CR->>CR: reject weak PINs, BCrypt hash
    CR->>DB: pin_hash, pin_attempts 0, outbox credit.card.pin-changed
    CR-)K: relay events to notification
```

### Sequence — card purchase authorization

```mermaid
sequenceDiagram
    autonumber
    participant MN as Simulated network or merchant
    participant CR as CardAuthorizationService
    participant DB as credit DB
    MN->>CR: POST /internal/v1/cards/authorize panToken, amount, merchantReference, pinBlock optional
    CR->>DB: SELECT card_transactions by merchant_reference
    alt already processed
        CR-->>MN: previous decision, idempotent
    else new
        CR->>DB: SELECT card_accounts FOR UPDATE
        CR->>CR: card ACTIVE, not expired, PIN check if present, attempts < 3
        alt available_credit >= amount
            CR->>DB: INSERT card_transactions PURCHASE AUTHORIZED, available_credit -= amount, unbilled += amount
            CR->>DB: outbox credit.card.transaction-posted cardLast4, amount
            CR-->>MN: APPROVED authCode
        else insufficient
            CR->>DB: INSERT card_transactions DECLINED reason
            CR-->>MN: DECLINED INSUFFICIENT_CREDIT
        end
    end
```

### Sequence — statement generation and card payment saga

```mermaid
sequenceDiagram
    autonumber
    participant BS as BillingScheduler
    participant CR as credit-service
    participant K as Kafka
    participant CB as core-banking
    actor C as Customer
    BS->>CR: daily run for accounts with cycle_day = today
    CR->>CR: interest if previous statement not paid in full, APR/365 x average daily balance
    CR->>CR: late fee slab if minimum due unpaid after due date
    CR->>CR: total = previous - payments + purchases + fees + interest
    CR->>CR: minimum = min total, max 5 percent of total, 200
    CR->>CR: due date = statement date + 20 days
    CR->>K: outbox credit.statement.generated statementId, cardLast4, totalDue, minimumDue, dueDate
    C->>CR: POST /api/v1/card-accounts/id/payments sourceAccountId, amount, Idempotency-Key
    CR->>CR: card_payments PENDING requestId
    CR->>K: outbox banking.credit-debit.requested CARD_PAYMENT
    K->>CB: consume, inbox check
    CB->>CB: ownership, funds, journal DEBIT customer, CREDIT CARD_SETTLEMENT
    CB->>K: outbox banking.credit-debit.completed or failed
    K->>CR: consume reply, inbox check
    alt completed
        CR->>CR: PAYMENT card_transaction, outstanding -= amount, available_credit += amount, statement paid_amount
        CR->>K: outbox credit.payment.received
    else failed
        CR->>CR: card_payments FAILED reason
    end
```

### Sequence — loan apply → approve → disbursement → EMI repayment

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant CR as credit-service
    participant K as Kafka
    participant CB as core-banking
    actor E as Bank employee
    C->>CR: POST /api/v1/loan-applications principal, tenure, income, obligations
    CR->>CR: score and FOIR = obligations + new EMI / income
    alt score >= 650 and FOIR <= 50 percent
        CR->>CR: APPROVED or PENDING_REVIEW by amount threshold
    else
        CR->>CR: REJECTED, outbox credit.loan.rejected
    end
    E->>CR: POST /api/v1/admin/loans/applications/id/approve, loans:manage
    CR->>CR: create LOANS, EMI = P r 1+r^n / 1+r^n - 1, full LOAN_SCHEDULE
    CR->>K: outbox credit.loan.approved + banking.credit-disbursement.requested
    K->>CB: consume, DEBIT LOAN_DISBURSEMENT, CREDIT customer account
    CB->>K: banking.credit-disbursement.completed
    K->>CR: loan ACTIVE, outbox credit.loan.disbursed
    loop each due date
        C->>CR: POST /api/v1/loans/id/repayments amount, Idempotency-Key
        CR->>K: banking.credit-debit.requested LOAN_REPAYMENT
        K->>CB: DEBIT customer, CREDIT LOAN_REPAYMENT
        CB->>K: banking.credit-debit.completed
        K->>CR: allocate interest first then principal, installment PAID, outbox credit.loan.emi-paid
    end
    Note over CR: OverdueScheduler marks unpaid installments OVERDUE, adds penalty, emits credit.loan.overdue
```

---

## 6. wallet-service

### Components

```mermaid
flowchart TB
    WalletController --> WalletService
    WalletController --> TransferService2["P2PTransferService"]
    BankLoadController --> BankTransferSagaService
    InternalPaymentController["InternalPaymentController<br/>/internal/v1/payments, refunds"] --> PaymentService
    WalletService & TransferService2 & PaymentService & BankTransferSagaService --> WalletLedger["WalletLedger<br/>journal + postings, ascending lock order"]
    WalletService & TransferService2 & PaymentService & BankTransferSagaService --> IdempotencyService
    BankingEventListener["BankingEventListener<br/>saga replies"] --> InboxGuard
    BankingEventListener --> BankTransferSagaService
    SagaTimeoutJob["SagaTimeoutJob<br/>PENDING older than 5 min"] --> BankTransferSagaService
    IdentityEventListener --> WalletService
    WalletLedger --> OutboxWriter
```

### ER (from `wallet-service` V1 baseline)

```mermaid
erDiagram
    WALLET_ACCOUNTS ||--o{ WALLET_POSTINGS : receives
    WALLET_JOURNAL ||--|{ WALLET_POSTINGS : "has 2 or more"
    WALLET_ACCOUNTS ||--o{ WALLET_PAYMENTS : pays
    WALLET_PAYMENTS ||--o{ WALLET_REFUNDS : refunded_by
    WALLET_ACCOUNTS ||--o{ BANK_TRANSFER_SAGAS : participates
    WALLET_ACCOUNTS {
        bigint id PK
        varchar account_type
        varchar system_code
        bigint user_id
        char currency
        varchar normal_side
        boolean allow_negative
        varchar status
        decimal balance
        bigint version
    }
    WALLET_JOURNAL {
        bigint id PK
        varchar journal_type
        varchar reference
        char currency
        decimal total_amount
        varchar correlation_id
    }
    WALLET_POSTINGS {
        bigint id PK
        bigint journal_id FK
        bigint account_id FK
        varchar direction
        decimal amount
        decimal balance_after
    }
    WALLET_PAYMENTS {
        bigint id PK
        varchar order_id UK
        bigint wallet_id FK
        bigint merchant_org_id
        decimal amount
        decimal refunded_amount
        varchar status
        bigint capture_journal_id
        bigint version
    }
    WALLET_REFUNDS {
        bigint id PK
        bigint payment_id FK
        varchar refund_reference
        decimal amount
        bigint journal_id
    }
    BANK_TRANSFER_SAGAS {
        varchar id PK
        varchar saga_type
        bigint wallet_id FK
        varchar bank_account_id
        decimal amount
        varchar status
        bigint hold_journal_id
        bigint final_journal_id
        int publish_attempts
        datetime last_published_at
    }
```

System wallet accounts (`account_type=SYSTEM`, `system_code`): `BANK_SETTLEMENT`, `PENDING_UNLOAD`,
`MERCHANT_SETTLEMENT`, `TOPUP_SOURCE`.

### Saga state

```mermaid
stateDiagram-v2
    [*] --> PENDING: request accepted, outbox command
    PENDING --> PENDING: SagaTimeoutJob re-publishes after 5 min
    PENDING --> COMPLETED: completed reply
    PENDING --> FAILED: load failed reply
    PENDING --> COMPENSATED: unload failed reply, hold released
    COMPLETED --> [*]
    FAILED --> [*]
    COMPENSATED --> [*]
```

### Sequence — bank → wallet load saga

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant W as wallet-service
    participant K as Kafka
    participant CB as core-banking
    C->>W: POST /api/v1/wallets/id/load-from-bank accountId, amount, Idempotency-Key
    W->>W: tx: bank_transfer_sagas LOAD PENDING sagaId, outbox banking.wallet-load.requested
    W-->>C: 202 sagaId PENDING
    W-)K: relay to banking.commands key sagaId
    K-)CB: consume, processed_events check by eventId and sagaId
    alt owner, ACTIVE, funds ok
        CB->>CB: journal DEBIT customer account, CREDIT WALLET_SETTLEMENT GL
        CB-)K: banking.wallet-load.completed
    else
        CB-)K: banking.wallet-load.failed reason
    end
    K-)W: consume reply, inbox check
    alt completed
        W->>W: journal DEBIT BANK_SETTLEMENT, CREDIT customer wallet, saga COMPLETED
        W-)K: wallet.bank-load.completed
    else failed
        W->>W: saga FAILED reason
        W-)K: wallet.bank-load.failed
    end
```

### Sequence — wallet → bank unload saga with compensation

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant W as wallet-service
    participant K as Kafka
    participant CB as core-banking
    C->>W: POST /api/v1/wallets/id/unload-to-bank accountId, amount, Idempotency-Key
    W->>W: lock wallet FOR UPDATE, balance >= amount, not FROZEN
    W->>W: hold journal DEBIT customer wallet, CREDIT PENDING_UNLOAD, saga UNLOAD PENDING
    W->>W: outbox banking.wallet-unload.requested
    W-->>C: 202 sagaId
    W-)K: relay
    K-)CB: consume, idempotent on sagaId
    alt account ACTIVE and owned
        CB->>CB: journal DEBIT WALLET_SETTLEMENT, CREDIT customer account
        CB-)K: banking.wallet-unload.completed
    else
        CB-)K: banking.wallet-unload.failed reason
    end
    K-)W: consume reply
    alt completed
        W->>W: final journal DEBIT PENDING_UNLOAD, CREDIT BANK_SETTLEMENT, saga COMPLETED
        W-)K: wallet.bank-unload.completed
    else failed - compensation
        W->>W: release journal DEBIT PENDING_UNLOAD, CREDIT customer wallet, saga COMPENSATED
        W-)K: wallet.bank-unload.failed
    end
    Note over W,CB: no reply within 5 min means SagaTimeoutJob re-publishes the same command with the same sagaId
```

---

## 7. commerce-service

### Components

```mermaid
flowchart TB
    CatalogueController --> ProductService
    CartController --> CartService
    CartService --> CouponService
    CheckoutController --> CheckoutService
    CheckoutService --> OrderRepository
    CheckoutService --> WalletClient["WalletClient<br/>RestClient, X-Internal-Token, timeouts"]
    ReturnController --> ReturnService
    ReturnService --> WalletClient
    MerchantController --> OrderService
    WalletEventListener --> InboxGuard
    WalletEventListener --> OrderService
    CheckoutService & ReturnService & OrderService --> OutboxWriter
```

### ER

```mermaid
erDiagram
    PRODUCTS ||--o{ CART_ITEMS : in
    CARTS ||--o{ CART_ITEMS : contains
    ORDERS ||--|{ ORDER_ITEMS : contains
    ORDERS ||--o{ RETURNS : has
    COUPONS ||--o{ ORDERS : applied_to
    PRODUCTS {
        bigint id PK
        bigint merchant_org_id
        varchar sku UK
        varchar name
        decimal price
        int stock
        bigint version
    }
    CARTS {
        bigint id PK
        bigint customer_user_id
        varchar status
    }
    CART_ITEMS {
        bigint cart_id FK
        bigint product_id FK
        int quantity
    }
    COUPONS {
        varchar code PK
        varchar discount_type
        decimal discount_value
        decimal max_discount
        datetime valid_until
        int usage_limit
    }
    ORDERS {
        varchar id PK
        bigint customer_user_id
        bigint merchant_org_id
        decimal subtotal
        decimal discount
        decimal total
        varchar coupon_code FK
        varchar status
        varchar payment_reference
        bigint version
    }
    ORDER_ITEMS {
        varchar order_id FK
        bigint product_id
        int quantity
        decimal unit_price
    }
    RETURNS {
        bigint id PK
        varchar order_id FK
        decimal amount
        varchar status
        varchar refund_reference
    }
```

### Sequence — checkout paid by wallet, then refund

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant CO as commerce-service
    participant W as wallet-service
    participant K as Kafka
    C->>CO: POST /api/v1/customer/orders/checkout cartId, coupon, Idempotency-Key
    CO->>CO: tx1: reserve stock with version check, price snapshot, coupon, order PENDING_PAYMENT
    CO->>CO: outbox commerce.order.placed
    CO->>W: POST /internal/v1/payments orderId, walletUserId, amount, Idempotency-Key order-orderId
    W->>W: lock wallet, balance check, journal DEBIT customer wallet CREDIT MERCHANT_SETTLEMENT
    W->>W: wallet_payments CAPTURED unique order_id, outbox wallet.payment.captured
    alt 201 captured
        W-->>CO: paymentId
        CO->>CO: order PAID, outbox commerce.order.paid
        CO-->>C: 201 order PAID
    else 422 insufficient funds
        W-->>CO: problem INSUFFICIENT_FUNDS
        CO->>CO: release stock, order CANCELLED, outbox commerce.order.cancelled
        CO-->>C: 422
    else timeout or 5xx
        CO->>CO: order stays PENDING_PAYMENT
        Note over CO,W: reconciler retries with the same key or learns outcome from wallet.payment.captured
        CO-->>C: 202 payment pending
    end
    C->>CO: POST /api/v1/customer/orders/id/returns items, reason
    CO->>CO: RETURNS REQUESTED, merchant approves, outbox commerce.return.approved
    CO->>W: POST /internal/v1/refunds paymentId, refundReference, amount
    W->>W: refunded_amount + amount <= amount, journal DEBIT MERCHANT_SETTLEMENT CREDIT customer wallet
    W-->>CO: 201 refund, outbox wallet.refund.completed
    CO->>CO: order REFUNDED or PARTIALLY_REFUNDED, outbox commerce.order.refunded
```

---

## 8. notification-service

### Components

```mermaid
flowchart TB
    Listeners["Kafka listeners<br/>identity, banking, credit, wallet, commerce events"] --> InboxGuard
    Listeners --> EventRouter["NotificationEventRouter<br/>eventType to template"]
    EventRouter --> PreferenceService
    EventRouter --> ContactDirectory["ContactDirectory<br/>recipient_contacts read model"]
    EventRouter --> TemplateRenderer
    EventRouter --> Dispatchers
    Dispatchers --> EmailChannel["EmailChannel<br/>JavaMail to Mailpit"]
    Dispatchers --> SmsChannel["SmsChannel<br/>mock, writes sms_outbox"]
    Dispatchers --> InAppChannel["InAppChannel<br/>notifications table"]
    RetryScheduler --> Dispatchers
    NotificationController --> InAppChannel
    PreferenceController --> PreferenceService
```

### ER (from `notification-service` V1 baseline)

```mermaid
erDiagram
    RECIPIENT_CONTACTS ||--o{ NOTIFICATIONS : receives
    RECIPIENT_CONTACTS ||--o{ NOTIFICATION_PREFERENCES : configures
    NOTIFICATIONS {
        bigint id PK
        bigint user_id
        varchar channel
        varchar event_type
        varchar source_event_id
        varchar subject
        text body
        varchar status
        int attempts
        datetime next_attempt_at
        datetime read_at
    }
    NOTIFICATION_PREFERENCES {
        bigint user_id
        varchar category
        varchar channel
        boolean enabled
    }
    RECIPIENT_CONTACTS {
        bigint user_id PK
        varchar email
        varchar phone
        varchar full_name
    }
    SMS_OUTBOX {
        bigint id PK
        bigint notification_id
        varchar phone_masked
        text message
        varchar status
    }
    PROCESSED_EVENTS {
        varchar event_id PK
        varchar consumer
        datetime processed_at
    }
```

### Sequence — notification fan-out with DLT

```mermaid
sequenceDiagram
    autonumber
    participant K as Kafka topic
    participant L as Listener
    participant DB as notification DB
    participant M as Mailpit
    participant DLT as topic.DLT
    K->>L: envelope eventType banking.transaction.posted
    L->>DB: BEGIN, INSERT processed_events eventId
    alt duplicate eventId
        L->>DB: ROLLBACK, skip and ack
    else new
        L->>DB: load contact + preferences for customerUserId
        L->>DB: INSERT notifications EMAIL PENDING, IN_APP DELIVERED, SMS row in sms_outbox if enabled
        L->>DB: COMMIT, ack offset
        L->>M: send email after commit
        alt SMTP ok
            L->>DB: EMAIL SENT
        else SMTP error
            L->>DB: EMAIL RETRY attempts++, RetryScheduler backoff, FAILED after 5
        end
    end
    Note over K,L: poison message, for example bad JSON or repeated DB failure
    L->>L: DefaultErrorHandler exponential backoff, 3 retries
    L->>DLT: DeadLetterPublishingRecoverer with original headers + exception
    Note over DLT: ops inspect, fix, replay via admin endpoint or kafka-console tooling
```

Channel delivery happens **after** commit so an SMTP outage never blocks offset commits or causes a
consumer rebalance storm; delivery retries live in the `notifications` table, not in Kafka.
