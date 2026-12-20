# credit-service

`credit-service` (port **18086**, package `com.finflow.credit`, MySQL schema **`credit`**) owns FinFlow's credit
products: card applications, decisioning, issuance, activation, PIN management, card transactions, billing statements,
interest and late fees, card bill payments, disputes, and personal loans with EMI schedules, disbursement, repayment and overdue handling.

Money always moves in core banking (`banking-service`). This service sends saga commands on `banking.commands` and
applies the replies from `banking.events`. Kafka topic names and event type names follow the platform blueprint
(`credit.events`, `credit.card.*`, `credit.loan.*`, ...).

> **Simulation notice.** The credit bureau, card network and card plastics are simulated. This service is **not**
> PCI DSS compliant and must not handle real card data.

---

## 1. Domain and state machines

### Card application and card

* **Scoring.** The score is a pure function of income, obligations, employment, age and KYC (see §4). The score
  decides the outcome:
  * `REJECTED` when the age is under 21 or over 70, FOIR is above 65%, or the score is below 600.
  * `MANUAL_REVIEW` when the score is 600–649, the proposed limit is below ₹10,000, or KYC is not verified.
  * `APPROVED` otherwise. The account is opened and a card is issued at once.
* **Product tier.** `PLATINUM` (score ≥ 750, APR 30%, 3× monthly income, cap ₹5,00,000), `GOLD` (≥ 700, 36%, 2×,
  ₹2,00,000), `CLASSIC` (42%, 1×, ₹75,000). Limit = min(requested, income multiple, tier cap), floored to ₹1,000.
* **Issuance.** A 16-digit Luhn-valid PAN is generated on BIN `4xxxxx`. Only BIN, last4, an HMAC-SHA256 token and
  the expiry are stored. The full PAN is never persisted, returned or logged. CVV is never generated or stored. Cards
  are valid for 5 years.
* **Activation.** The customer quotes last4 + expiry month/year. The first activation also activates the card account.
* **PIN.** 4 digits; repeated or sequential digits are rejected. Stored only as a BCrypt hash. Three wrong *current*
  PINs move the card to `PIN_LOCKED` (`423`). An employee unlock clears the PIN so the customer must set a new one.
* **Block.** `TEMPORARY` blocks can be reversed. `LOST` / `STOLEN` blocks are permanent and issue a replacement card
  on the same account.

```mermaid
stateDiagram-v2
    [*] --> ISSUED: application APPROVED / employee approve
    ISSUED --> ACTIVE: activate (last4 + expiry)
    ACTIVE --> PIN_LOCKED: 3 wrong current PINs
    PIN_LOCKED --> ACTIVE: employee unlock (PIN cleared)
    ACTIVE --> BLOCKED: block TEMPORARY
    BLOCKED --> ACTIVE: unblock
    ACTIVE --> BLOCKED_PERMANENT: block LOST / STOLEN
    BLOCKED_PERMANENT --> [*]: replacement card issued
    note right of BLOCKED_PERMANENT: status BLOCKED with blockType LOST/STOLEN
```

### Card transactions

| Type | Direction | Notes |
|---|---|---|
| `PURCHASE` | debit | Idempotent per account on `merchantReference` (201 new, 200 duplicate, 409 when the same reference is reused for a different amount). |
| `REFUND` | credit | Must reference a purchase. Total refunds ≤ purchase amount. |
| `PAYMENT` | credit | Bill payment applied after the core-banking debit completes. |
| `INTEREST`, `LATE_FEE` | debit | Posted by the billing run. |
| `DISPUTE_CREDIT` | credit | Provisional credit when a dispute is opened. |
| `DISPUTE_REVERSAL` | debit | Dispute lost; the provisional credit is taken back. |

Every posting locks the card account row (`SELECT … FOR UPDATE`, lock order account → card). Concurrent purchases
can therefore never push `outstanding` above `creditLimit`. System postings use references starting with `~`, which
the public `merchantReference` pattern rejects.

### Disputes

`OPEN` (provisional `DISPUTE_CREDIT`) → `RESOLVED_WON` (credit kept) or `RESOLVED_LOST` (`DISPUTE_REVERSAL` posted).
Only purchases can be disputed. A dispute must be raised within 120 days, there is one dispute per transaction, and
the amount is at most the purchase minus refunds.

### Loans

```mermaid
stateDiagram-v2
    [*] --> PENDING_REVIEW: apply (eligible)
    [*] --> REJECTED: apply (ineligible, auto)
    PENDING_REVIEW --> REJECTED: employee reject
    PENDING_REVIEW --> APPROVED: employee approve
    APPROVED --> DISBURSEMENT_PENDING: loan created + banking.credit-disbursement.requested
    DISBURSEMENT_PENDING --> ACTIVE: credit-disbursement.completed (schedule generated)
    DISBURSEMENT_PENDING --> DISBURSEMENT_FAILED: credit-disbursement.failed
    ACTIVE --> OVERDUE: installment past due (penalty 2%)
    OVERDUE --> ACTIVE: arrears repaid
    ACTIVE --> CLOSED: last installment paid / full prepayment
    OVERDUE --> CLOSED: full repayment
```

* **Eligibility.** The simulated score must be ≥ 650 and post-loan FOIR `(existing EMIs + new EMI) / monthly income`
  must be ≤ 50%. KYC must be verified and the applicant must be 21–65. Principal ₹10,000–₹25,00,000; tenure 6–84
  months.
* **Pricing.** Score ≥ 780 → 10.5% p.a., ≥ 720 → 12%, otherwise 14%.
* **Installments** (`loan_schedule`): `PENDING` → `PARTIALLY_PAID` / `OVERDUE` → `PAID`. When a loan closes early, the
  remaining installments become `CANCELLED`. A payment is allocated penalty → interest → principal.
* **Repayment.** `EMI` pays the oldest open installments first. With no amount, it pays everything due today plus
  arrears, or the next installment if nothing is due yet. `PREPAYMENT` first clears arrears. The remainder reduces
  principal, and the untouched installments are re-amortised over the remaining tenure (lower EMI). Paying the full
  outstanding principal closes the loan; interest for future periods is not charged. Only one repayment can be in
  flight per loan.

---

## 2. Endpoints

Every `/api/**` call needs `Authorization: Bearer <identity JWT>`. Customers only see their own resources; other
customers' ids return `404`. The matching `*:manage` permission (employees) sees everything.

| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | `/api/v1/card-applications` | `cards:write` | **Idempotency-Key**. 201 with the decision (and card when approved). |
| GET | `/api/v1/card-applications` | `cards:read` | Cursor list; `status=MANUAL_REVIEW` is the employee queue. |
| GET | `/api/v1/card-applications/{id}` | `cards:read` | |
| POST | `/api/v1/card-applications/{id}/approve` | `cards:manage` | Optional `creditLimit`, `productTier`. Issues the card. |
| POST | `/api/v1/card-applications/{id}/reject` | `cards:manage` | `reason` required. |
| GET | `/api/v1/cards` | `cards:read` | Own cards; `customerUserId` filter for managers. |
| GET | `/api/v1/cards/{id}` | `cards:read` | Masked PAN only. |
| POST | `/api/v1/cards/{id}/activate` | `cards:write` | `last4`, `expiryMonth`, `expiryYear`. |
| POST | `/api/v1/cards/{id}/pin` | `cards:write` | Set (first time) or change (`currentPin`). 423 `PIN_LOCKED`. |
| POST | `/api/v1/cards/{id}/pin/unlock` | `cards:manage` | |
| POST | `/api/v1/cards/{id}/block` | `cards:write` | `TEMPORARY` / `LOST` / `STOLEN`. |
| POST | `/api/v1/cards/{id}/unblock` | `cards:write` | Temporary blocks only. |
| POST | `/api/v1/cards/{id}/limit-requests` | `cards:write` | 201, `PENDING`. |
| GET | `/api/v1/card-limit-requests` | `cards:read` | |
| POST | `/api/v1/card-limit-requests/{id}/approve` | `cards:manage` | Optional `approvedLimit`. |
| POST | `/api/v1/card-limit-requests/{id}/reject` | `cards:manage` | |
| POST | `/api/v1/cards/{id}/transactions` | `cards:write` | Purchase; idempotent on `merchantReference`. |
| GET | `/api/v1/cards/{id}/transactions` | `cards:read` | Cursor list. |
| POST | `/api/v1/cards/{id}/transactions/{txId}/refunds` | `cards:write` | Idempotent on `merchantReference`. |
| POST | `/api/v1/cards/{id}/transactions/{txId}/disputes` | `cards:write` | **Idempotency-Key**. |
| GET | `/api/v1/disputes` | `cards:read` | |
| GET | `/api/v1/disputes/{id}` | `cards:read` | |
| POST | `/api/v1/disputes/{id}/resolve` | `cards:manage` | `outcome` = `WON` / `LOST`. |
| GET | `/api/v1/card-accounts/{id}` | `cards:read` | Limit, outstanding, available credit, cards. |
| GET | `/api/v1/card-accounts/{id}/statements` | `cards:read` | |
| GET | `/api/v1/statements/{id}` | `cards:read` | Statement with lines. |
| POST | `/api/v1/card-accounts/{id}/payments` | `cards:write` | **Idempotency-Key**. `MINIMUM` / `FULL` / `CUSTOM`. 202, saga. |
| GET | `/api/v1/card-accounts/{id}/payments` | `cards:read` | |
| GET | `/api/v1/card-payments/{id}` | `cards:read` | |
| POST | `/api/v1/admin/billing/run?asOf=&cardAccountId=` | `cards:manage` | Billing cycle on demand. |
| POST | `/api/v1/loans/eligibility` | `loans:read` | Eligibility, reasons, rate, EMI, max eligible principal. |
| POST | `/api/v1/loans/quote` | `loans:read` | EMI quote; `includeSchedule=true` adds amortisation. |
| POST | `/api/v1/loan-applications` | `loans:write` | **Idempotency-Key**. 201 (`PENDING_REVIEW` or auto `REJECTED`). |
| GET | `/api/v1/loan-applications` | `loans:read` | |
| GET | `/api/v1/loan-applications/{id}` | `loans:read` | |
| POST | `/api/v1/loan-applications/{id}/approve` | `loans:manage` | Starts the disbursement saga. |
| POST | `/api/v1/loan-applications/{id}/reject` | `loans:manage` | |
| GET | `/api/v1/loans` | `loans:read` | |
| GET | `/api/v1/loans/{id}` | `loans:read` | Outstanding principal, next due date, amount due. |
| GET | `/api/v1/loans/{id}/schedule` | `loans:read` | |
| POST | `/api/v1/loans/{id}/repayments` | `loans:write` | **Idempotency-Key**. `EMI` / `PREPAYMENT`. 202, saga. |
| GET | `/api/v1/loans/{id}/repayments` | `loans:read` | |
| POST | `/api/v1/admin/loans/overdue/run?asOf=` | `loans:manage` | Overdue sweep on demand. |
| POST | `/internal/v1/cards/{id}/authorizations` | `X-Internal-Token` | Simulated card-network purchase. |

**Pagination.** `limit` (default 20, max 100) and `cursor`. The response is `{items, nextCursor, hasMore}`, ordered
newest first.

**Idempotency.** `Idempotency-Key` is scoped to the caller. Replays return the stored response with
`Idempotency-Replayed: true`. Reusing a key with a different body returns `409 IDEMPOTENCY_KEY_REUSED`. A missing key
returns `400 IDEMPOTENCY_KEY_REQUIRED`.

**Errors.** RFC 7807 `application/problem+json` with `code`, `correlationId` and field `errors`. Examples:
`INSUFFICIENT_CREDIT`, `CARD_NOT_ACTIVE`, `PIN_LOCKED`, `INVALID_PIN`, `MERCHANT_REFERENCE_CONFLICT`,
`DISPUTE_WINDOW_EXPIRED`, `LOAN_APPLICATION_PENDING`, `REPAYMENT_IN_PROGRESS`, `CUSTOMER_NOT_ELIGIBLE`.

---

## 3. Formulas

### Billing (blueprint §8)

| Quantity | Formula |
|---|---|
| Total due | `opening balance − payments/credits + purchases/debits + fees + interest` (floored at 0) |
| Minimum due | `min(totalDue, max(5% × totalDue, ₹200))` (0 when nothing is due) |
| Due date | `statementDate + 20 days` |
| Interest | `Σ daily positive balances × APR / 365`, rounded to paise. Charged only when the previous statement was not paid in full. |
| Late fee | Charged once when the minimum due is unpaid after the due date. By total due: ≤ ₹500: 0; ≤ ₹5,000: 400; ≤ ₹10,000: 750; ≤ ₹25,000: 950; ≤ ₹50,000: 1,100; above: 1,300. |

Each account has a cycle day (1–28). The daily run (`finflow.lending.billing.cron`, default 00:30 IST) generates
statements for accounts whose cycle day is today, then charges late fees. The admin endpoint runs the same code for
any `asOf`. Re-runs are safe because there is one statement per account per date and fee references are
deterministic.

### EMI

```
r   = annualRate / 12
EMI = P · r · (1 + r)^n / ((1 + r)^n − 1)        (r = 0 ⇒ EMI = P / n)
```

The calculation uses `MathContext.DECIMAL128` and rounds to paise with HALF_EVEN. Example: ₹1,00,000 at 12% for 12
months gives an EMI of **₹8,884.88**. In the schedule, `interest_i = round(balance × r)` and
`principal_i = EMI − interest_i`. The last installment absorbs rounding, so Σ principal equals P exactly. Overdue
installments carry a one-time penalty of 2% of the installment.

### Credit score (simulated bureau)

`score = clamp(300..900, 300 + income + FOIR + employment + age + KYC)`

* income (annual): ≥ 24L 250, ≥ 12L 200, ≥ 6L 150, ≥ 3L 100, ≥ 1.5L 50
* FOIR: ≤ 20% 200, ≤ 35% 150, ≤ 50% 80, ≤ 65% 20, else −50
* employment: SALARIED 80, SELF_EMPLOYED 60, RETIRED 40, STUDENT 10, UNEMPLOYED 0
* age: 25–55 → 50, 21–24 / 56–65 → 25
* KYC verified: 50

Every pull is stored in `credit_scores` with the breakdown and model version.

---

## 4. Events

All messages use the platform envelope `{eventId, eventType, version, occurredAt, source: "credit-service",
correlationId, aggregateType, aggregateId, customerUserId, payload}`. They are written to `outbox_events` in the
business transaction. A relay publishes them with headers `eventId`, `eventType` and `X-Correlation-Id`, using
`FOR UPDATE SKIP LOCKED`, back-off, and `FAILED` after 10 attempts. Card payloads carry **`cardLast4` only**, and
account numbers are masked.

**Produced on `credit.events`** (key = aggregate id):

| eventType | When |
|---|---|
| `credit.card.application-submitted` / `-approved` / `-rejected` | Card application lifecycle. |
| `credit.card.issued` | Card issued (new or replacement). |
| `credit.card.activated` | Card activated. |
| `credit.card.blocked` | Block, or PIN lockout (`reason=PIN_LOCKED`). |
| `credit.card.pin-changed` | PIN set or changed. |
| `credit.card.transaction-posted` | Purchase or refund posted. |
| `credit.statement.generated` | `{statementId, cardLast4, totalDue, minimumDue, dueDate}`. |
| `credit.payment.received` | Card payment applied. |
| `credit.fee.charged` | `INTEREST` / `LATE_FEE` posted. |
| `credit.dispute.opened` / `credit.dispute.resolved` | Dispute lifecycle. |
| `credit.loan.applied` / `approved` / `rejected` / `disbursed` | Loan lifecycle. |
| `credit.loan.emi-paid` | Any completed repayment (EMI or prepayment). |
| `credit.loan.overdue` | Installment marked overdue (with penalty). |
| `credit.loan.disbursement-failed`, `credit.loan.repayment-failed`, `credit.loan.closed` | Added on top of the blueprint list, for notifications. |

**Produced on `banking.commands`** (key = core-banking account id):

| eventType | Payload |
|---|---|
| `banking.credit-debit.requested` | `{requestId, referenceType: CARD_PAYMENT \| LOAN_REPAYMENT, referenceId, accountId, customerUserId, amount, currency}` |
| `banking.credit-disbursement.requested` | `{requestId, loanId, accountId, customerUserId, amount, currency}` |

Unanswered commands are re-published with the same `requestId` after 5 minutes, at most 10 times
(`BankRequestRetryJob`). Core banking is idempotent on `requestId`.

**Consumed.**

| Topic | eventType | Handling |
|---|---|---|
| `banking.events` | `banking.credit-debit.completed` / `.failed`, `banking.credit-disbursement.completed` / `.failed` | The inbox (`processed_events`) plus the `bank_requests` state machine (only `PENDING` transitions) give exactly-once effect. |
| `identity.events` | `identity.customer.registered`, `identity.kyc.submitted` / `approved` / `rejected`, `identity.customer.status-changed` | Upserts the `customer_status` projection used to gate applications. |

Consumers retry with exponential back-off (3 retries). After that, the message goes to `<topic>.DLT`.

---

## 5. Architecture

### HLD

```mermaid
flowchart LR
    Client -->|JWT| GW[api-gateway]
    GW --> LS[credit-service :18086]
    Network[Simulated card network] -->|X-Internal-Token| LS
    LS -->|JWKS| ID[identity-service]
    LS --- DB[(MySQL schema lending)]
    LS -->|credit.events| K[(Kafka)]
    LS -->|banking.commands| K
    K -->|banking.events| LS
    K -->|identity.events| LS
    K -->|banking.commands| AS[banking-service]
    AS -->|banking.events| K
    K -->|credit.events| NS[notification-service]
```

### LLD: components

```mermaid
flowchart TB
    subgraph web
        CAC[CardApplicationController]
        CC[CardController]
        CLC[CardLimitRequestController]
        BC[BillingController]
        DC[DisputeController]
        LC[LoanController]
        ICC[InternalCardController]
    end
    subgraph application
        CAS[CardApplicationService] --> CSE[CreditScoringEngine]
        CAS --> CDP[CardDecisionPolicy]
        CAS --> CIS[CardIssuanceService] --> PV[PanVault]
        CS[CardService] --> PE[BCrypt PinEncoder]
        CTS[CardTransactionService]
        SG[StatementGenerator] --> BCalc[BillingCalculator]
        BR[BillingRunner] --> SG
        BR --> LFS[LateFeeService]
        CPS[CardPaymentService]
        DS[DisputeService]
        LES[LoanEligibilityService] --> CSE
        LSvc[LoanService] --> EMI[EmiCalculator]
        LRS[LoanRepaymentService] --> EMI
        LOJ[LoanOverdueJob] --> LOS[LoanOverdueService]
    end
    subgraph messaging
        BCS[BankingCommandService] --> OB[OutboxService]
        OR[OutboxRelay]
        BRH[BankingReplyHandler] --> IG[InboxGuard]
        IEH[IdentityEventHandler]
    end
    CPS --> BCS
    LSvc --> BCS
    LRS --> BCS
    BRH -->|CARD_PAYMENT| CPS
    BRH -->|LOAN_DISBURSEMENT| LSvc
    BRH -->|LOAN_REPAYMENT| LRS
    CAC --> CAS
    CC --> CS
    CC --> CTS
    CC --> DS
    BC --> CPS
    BC --> BR
    LC --> LSvc
    LC --> LRS
    LC --> LES
```

### LLD: data model

```mermaid
erDiagram
    credit_scores ||--o{ card_applications : explains
    credit_scores ||--o{ loan_applications : explains
    card_applications ||--o| card_accounts : opens
    card_accounts ||--o{ cards : has
    card_accounts ||--o{ card_limit_requests : has
    card_accounts ||--o{ card_transactions : posts
    card_accounts ||--o{ billing_statements : bills
    billing_statements ||--o{ statement_lines : contains
    card_transactions ||--o| statement_lines : billed_as
    card_accounts ||--o{ card_payments : receives
    card_transactions ||--o| disputes : disputed_by
    loan_applications ||--o| loans : becomes
    loans ||--o{ loan_schedule : amortises
    loans ||--o{ loan_repayments : repaid_by
    bank_requests }o--|| card_payments : "CARD_PAYMENT"
    bank_requests }o--|| loans : "LOAN_DISBURSEMENT"
    bank_requests }o--|| loan_repayments : "LOAN_REPAYMENT"
    customer_status { bigint customer_user_id PK }
    outbox_events { varchar event_id UK }
    processed_events { varchar event_id PK }
    idempotency_keys { varchar caller }
    audit_log { bigint id PK }
```

### LLD: card payment saga

```mermaid
sequenceDiagram
    actor C as Customer
    participant L as credit-service
    participant DB as lending DB
    participant K as Kafka
    participant A as banking-service
    C->>L: POST /card-accounts/{id}/payments (Idempotency-Key)
    L->>DB: lock account, card_payment PENDING, bank_request PENDING, outbox(banking.credit-debit.requested)
    L-->>C: 202 PENDING
    L->>K: relay → banking.commands
    K->>A: credit-debit.requested (requestId)
    A->>A: debit savings, idempotent on requestId
    A->>K: banking.events credit-debit.completed
    K->>L: reply (eventId)
    L->>DB: inbox insert, bank_request COMPLETED, lock account, PAYMENT txn, outstanding −= amount, statement paid
    L->>K: credit.payment.received (cardLast4)
    Note over L: duplicate eventId → inbox skip. New eventId for a done request → state check skip
```

### LLD: loan disbursement

```mermaid
sequenceDiagram
    actor E as Employee
    participant L as credit-service
    participant K as Kafka
    participant A as banking-service
    E->>L: POST /loan-applications/{id}/approve
    L->>L: loan DISBURSEMENT_PENDING, bank_request, outbox(credit.loan.approved, banking.credit-disbursement.requested)
    L->>K: relay
    K->>A: credit-disbursement.requested
    A->>K: credit-disbursement.completed / failed
    K->>L: reply
    alt completed
        L->>L: loan ACTIVE, generate amortisation schedule (due = disbursedOn + i months)
        L->>K: credit.loan.disbursed
    else failed
        L->>L: loan DISBURSEMENT_FAILED
        L->>K: credit.loan.disbursement-failed
    end
```

### Consistency notes

* Each posting locks its account (account → card). This serialises spending and keeps `available = limit −
  outstanding` exact.
* Payments are applied to `billedBalance` first. A statement's status moves `OPEN` → `PAID_MIN` / `PAID_FULL`.
* The outbox row is written in the same transaction as the state change. The relay sends at least once, and
  consumers de-duplicate by `eventId`.
* Schedulers run per account / loan in separate transactions. A failure is logged and counted; it does not abort the
  batch.

---

## 6. Configuration

| Variable | Default (dev) | Purpose |
|---|---|---|
| `SERVER_PORT` | `18086` | HTTP port |
| `DB_URL` | `jdbc:mysql://localhost:3307/credit?…` | MySQL schema `credit` |
| `DB_USERNAME` / `DB_PASSWORD` | `lending_svc` / `finflow` | DB credentials |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka |
| `IDENTITY_JWKS_URL` | `http://localhost:18081/.well-known/jwks.json` | JWT verification keys |
| `IDENTITY_ISSUER` | `finflow-identity` | Required `iss` |
| `CARD_PAN_HMAC_KEY` | dev-only key | HMAC key for PAN tokens (≥ 32 chars) |
| `CARD_BIN` | `412345` | 6-digit BIN starting with 4 |
| `INTERNAL_API_TOKEN` | dev token | `X-Internal-Token` for `/internal/**` |
| `BILLING_CRON` / `LOAN_OVERDUE_CRON` | `0 30 0 * * *` / `0 0 1 * * *` | Scheduler times (Asia/Kolkata) |
| `SCHEDULING_ENABLED`, `OUTBOX_ENABLED`, `KAFKA_LISTENERS_ENABLED` | `true` | Feature switches |

Business rules live under `finflow.lending.*` in `application.properties`: limits, PIN attempts, dispute window,
billing percentages, loan score / FOIR / penalty / tenure / principal bounds. The `prod` profile reads every secret
and endpoint from the environment and has no defaults. Logs include `[cid=<correlationId>]`. Metrics are at
`/actuator/prometheus`. OpenAPI is at `/swagger-ui.html` (disabled in prod).

---

## 7. Running

```bash
# Standalone (MySQL on 3307 with schema `lending`, Kafka on 9092, identity-service on 18081)
source ../finflow-env.sh
mvn -B -s ../maven-settings.xml spring-boot:run

# Docker
docker build -t finflow/credit-service .
docker run --rm -p 18086:18086 -e DB_URL=... -e DB_USERNAME=lending_svc -e DB_PASSWORD=... \
  -e KAFKA_BOOTSTRAP_SERVERS=kafka:9092 -e IDENTITY_JWKS_URL=... -e CARD_PAN_HMAC_KEY=... \
  -e INTERNAL_API_TOKEN=... finflow/credit-service
```

Flyway creates the schema (`V1__baseline.sql`). Hibernate runs with `ddl-auto=validate`. A Postman collection is in
`postman/credit-service.postman_collection.json`.

---

## 8. Testing

```bash
mvn -B -s ../maven-settings.xml test      # unit + WebMvc slice
mvn -B -s ../maven-settings.xml verify    # + Testcontainers ITs (*IT.java; skipped without Docker)
```

| Test | Covers |
|---|---|
| `EmiCalculatorTest` | EMI ₹1,00,000 @ 12% × 12 = 8,884.88; zero rate; Σ principal = P; schedule continuity; inverse formula |
| `LoanInstallmentTest` | 2% penalty once; penalty → interest → principal allocation |
| `BillingCalculatorTest` | Minimum due, due date, daily-balance interest, late-fee slabs |
| `CreditScoringEngineTest` | Score bands, determinism, approve / review / reject, limit capping |
| `PanAndMaskingTest` | Luhn, PAN generation on BIN, HMAC token, masking, weak PINs |
| `CardServicePinTest` | BCrypt storage, 3-strike `PIN_LOCKED`, counter reset, ownership |
| `CardControllerWebMvcTest` | 401 / 403, 201 vs 200 duplicate, validation, Idempotency-Key required |
| `DuplicateCardTransactionIT` | Same `merchantReference` posted once; conflicting reuse rejected |
| `BankingReplyRedeliveryIT` | `credit-debit.completed` delivered 3× (two with the same eventId) applies once |
| `ConcurrentPurchaseIT` | 20 parallel ₹1,000 purchases on a ₹10,000 limit: exactly 10 succeed |

---

## 9. Known limitations

* The credit bureau, card network, plastics and statements delivery are **simulated**. This is not a PCI DSS
  environment.
* There is no separate authorisation/clearing split. A purchase posts immediately. There is no FX; the only
  currency is INR.
* Interest uses a daily-balance approximation over the statement period, and there is no grace-period purchase
  tracking per transaction.
* A loan prepayment does not charge broken-period interest for the current month.
* JWT permissions are a union across memberships; ownership is per customer (no organisation tenancy).
