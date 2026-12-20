# FinFlow commerce-service

Marketplace backend for FinFlow: merchants publish a catalogue and coupons, customers build a cart, check out into
one order per seller, pay from their FinFlow wallet, cancel, and request returns. Every order state change is audited
and published to Kafka as a blueprint event envelope through a transactional outbox.

| | |
|---|---|
| Port | `18083` |
| Base package | `com.finflow.commerce` |
| Database schema | `commerce` (MySQL 8, Flyway-managed, Hibernate `validate`) |
| Topic produced | `commerce.events` |
| Topics consumed | none |
| Depends on | identity-service (JWKS), wallet-service (payments/refunds), MySQL, Kafka, Redis (category cache) |

---

## 1. Order and return state machines

Orders are created with stock reserved (pessimistic row lock on each product) and then moved by the payment
settlement. Transitions are enforced by `OrderStatus.canTransitionTo` and guarded by an optimistic `@Version` column.

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PENDING_PAYMENT : stock reserved
    CREATED --> CANCELLED
    PENDING_PAYMENT --> CONFIRMED : wallet debit approved
    PENDING_PAYMENT --> PAYMENT_FAILED : debit declined (stock released)
    PENDING_PAYMENT --> ACTION_REQUIRED : outcome uncertain
    PENDING_PAYMENT --> CANCELLED
    PENDING_PAYMENT --> EXPIRED : reservation TTL
    ACTION_REQUIRED --> CONFIRMED : POST /pay succeeds
    ACTION_REQUIRED --> PAYMENT_FAILED
    ACTION_REQUIRED --> CANCELLED
    ACTION_REQUIRED --> EXPIRED
    PAYMENT_FAILED --> CANCELLED
    CONFIRMED --> FULFILMENT_PENDING : merchant starts fulfilment
    CONFIRMED --> FULFILLED
    CONFIRMED --> CANCELLED : wallet refund, stock restored
    FULFILMENT_PENDING --> FULFILLED
    FULFILLED --> [*]
    CANCELLED --> [*]
    EXPIRED --> [*]
```

Returns are only possible for `FULFILLED` orders:

```mermaid
stateDiagram-v2
    [*] --> REQUESTED : customer
    REQUESTED --> APPROVED : merchant
    REQUESTED --> REJECTED : merchant
    APPROVED --> COMPLETED : merchant, wallet refund + stock restock
    REJECTED --> [*]
    COMPLETED --> [*]
```

---

## 2. Endpoints and permissions

All `/api/v1/**` routes need an identity-service RS256 access token (`Authorization: Bearer ...`).
`admin:all` overrides every permission and organisation check. Merchant routes additionally require the
target seller to be one of the caller's `organisationIds` claims.

| Group | Method & path | Permission |
|---|---|---|
| Catalogue (browse) | `GET /api/v1/customer/categories` | `commerce:read` |
| | `GET /api/v1/customer/products/search?q=&categoryId=&page=&size=` | `commerce:read` |
| | `GET /api/v1/customer/products/{productId}` | `commerce:read` |
| Cart | `GET /api/v1/customer/carts` | `commerce:read` |
| | `POST /api/v1/customer/carts/items` | `commerce:write` |
| | `PUT /api/v1/customer/carts/items/{productId}` (quantity 0 removes) | `commerce:write` |
| | `DELETE /api/v1/customer/carts/items/{productId}` | `commerce:write` |
| | `DELETE /api/v1/customer/carts` | `commerce:write` |
| Checkout | `POST /api/v1/customer/carts/checkout` (`Idempotency-Key` required) | `commerce:write` |
| Orders | `POST /api/v1/customer/orders` (`Idempotency-Key` required) | `commerce:write` |
| | `GET /api/v1/customer/orders?limit=&cursor=` (cursor page) | `commerce:read` |
| | `GET /api/v1/customer/orders/{orderId}` | `commerce:read` |
| | `POST /api/v1/customer/orders/{orderId}/pay` | `commerce:write` |
| | `POST /api/v1/customer/orders/{orderId}/cancel` | `commerce:write` |
| Returns (customer) | `POST /api/v1/customer/orders/{orderId}/returns` | `commerce:write` |
| | `GET /api/v1/customer/orders/{orderId}/returns` | `commerce:read` |
| Merchant catalogue | `POST /api/v1/merchant/categories` | `commerce:merchant` |
| | `POST /api/v1/merchant/products` | `commerce:merchant` |
| | `PATCH /api/v1/merchant/products/{productId}` | `commerce:merchant` |
| Merchant coupons | `POST /api/v1/merchant/coupons` | `commerce:merchant` |
| Merchant orders | `GET /api/v1/merchant/orders?mineOnly=&sellerId=&limit=&cursor=` | `commerce:merchant` |
| | `GET /api/v1/merchant/orders/{orderId}` | `commerce:merchant` |
| | `POST /api/v1/merchant/orders/{orderId}/fulfilment/start` | `commerce:merchant` |
| | `POST /api/v1/merchant/orders/{orderId}/fulfilment/complete` | `commerce:merchant` |
| Merchant returns | `POST /api/v1/merchant/returns/{returnId}/approve` | `commerce:merchant` |
| | `POST /api/v1/merchant/returns/{returnId}/reject` | `commerce:merchant` |
| | `POST /api/v1/merchant/returns/{returnId}/complete` | `commerce:merchant` |
| Diagnostics | `GET /api/v1/health/dependencies` | `commerce:read` |
| Ops | `GET /actuator/health`, `/actuator/info`, `/actuator/prometheus` | public |
| | other `/actuator/**` | `admin:all` |
| Docs | `/v3/api-docs`, `/swagger-ui.html` | public (disabled by default in `prod`) |

**Shipment.** `POST /fulfilment/start` accepts an optional JSON body `{ "carrier", "trackingNumber" }`. A missing body uses carrier `FINFLOW` and tracking `FF` plus the order id. The customer order response includes `carrier`, `trackingNumber` and `shippedAt`. Completing an order that was never started still assigns those fields.

**Pagination.** Order lists return `{ "items": [...], "nextCursor": "...", "hasMore": true }`, newest first.
`limit` defaults to 20 (max 100). Pass `nextCursor` back as `cursor`; it is an opaque Base64URL keyset
(`createdAt`, `orderId`), so results stay stable while new orders arrive. The old unpaged call
(`GET /orders` with no params) keeps working and returns the first page.

**Errors.** Every error is RFC 7807 `application/problem+json`:

```json
{
  "type": "https://finflow.dev/problems/insufficient-stock",
  "title": "Conflict",
  "status": 409,
  "detail": "Only 1 left for product 12",
  "instance": "/api/v1/customer/orders",
  "code": "INSUFFICIENT_STOCK",
  "correlationId": "5f0c...",
  "errors": [ { "field": "items[0].quantity", "message": "must be greater than or equal to 1" } ]
}
```

**Idempotency.** `Idempotency-Key` on order creation and checkout is stored with a SHA-256 hash of the request;
a replay returns the original order, a different caller or payload returns `409 IDEMPOTENCY_KEY_CONFLICT`.

---

## 3. Payment via wallet-service

`payment.provider=wallet` (default) uses `WalletPaymentGateway`. The customer's own bearer token is forwarded, so
wallet-service enforces wallet ownership. The gateway call happens **outside** any database transaction; the
order row is updated in a short transaction afterwards. Keys are derived from the order id, so retries of the same
order can never debit twice.

| Purpose | Wallet call | Idempotency-Key | Retried? |
|---|---|---|---|
| Resolve wallet | `GET /api/v1/users/{customerUserId}/wallet` | – (read) | yes |
| Charge | `POST /api/v1/wallets/{walletId}/payments` | `commerce-pay-{orderId}` | yes |
| Refund (cancel / return complete) | `POST /api/v1/payments/orders/{orderId}/refunds` | `commerce-refund-{orderId}` | yes |

Resilience4j: `walletService` retry (3 attempts, exponential from 250 ms) only on I/O failures
(`ResourceAccessException`); wallet 4xx responses are business answers (declined, insufficient funds) and are
neither retried nor counted by the `walletService` circuit breaker. A timeout after the request was sent leaves the
order in `ACTION_REQUIRED`; `POST /pay` replays the same key safely. A background job also asks wallet
`GET /internal/v1/payments/orders/{orderId}` and confirms the order when the capture already exists.
`X-Correlation-Id` is forwarded on every call.

```mermaid
sequenceDiagram
    autonumber
    actor C as Customer
    participant API as commerce-service
    participant DB as MySQL (commerce)
    participant W as wallet-service
    participant K as Kafka commerce.events

    C->>API: POST /customer/orders (Idempotency-Key, Bearer)
    API->>DB: tx1: lock products, reserve stock, insert order (PENDING_PAYMENT), payment_outbox, domain_event_outbox(order.placed), audit
    API->>W: GET /users/{id}/wallet
    W-->>API: walletId
    API->>W: POST /wallets/{walletId}/payments (Idempotency-Key: commerce-pay-{orderId})
    alt approved
        W-->>API: 201 transactionId
        API->>DB: tx2: order CONFIRMED, payment refs, outbox(order.paid), audit
    else declined (4xx)
        W-->>API: 4xx problem
        API->>DB: tx2: order PAYMENT_FAILED, release stock, audit
    else timeout / 5xx after retries
        API->>DB: tx2: order ACTION_REQUIRED, audit
    end
    API-->>C: 201 OrderResponse
    loop every 500 ms
        API->>DB: SELECT ... FOR UPDATE SKIP LOCKED (due outbox rows)
        API->>K: send(key=orderId, envelope, headers)
        API->>DB: mark PUBLISHED / backoff
    end
```

`payment.provider=simulated` (local profile, tests) uses `MockPaymentGateway`; the request's `paymentOutcome`
(`APPROVED`, `DECLINED`, `UNCERTAIN`) chooses the result.

---

## 4. Events

Produced to `commerce.events` (3 partitions, key = `orderId` so all events of one order are ordered).
Kafka headers: `X-Correlation-Id`, `correlationId`, `eventId`, `eventType`. Producer: `acks=all`, idempotent.

| eventType | When | payload extras |
|---|---|---|
| `commerce.order.placed` | order created and stock reserved | – |
| `commerce.order.paid` | wallet debit approved | – |
| `commerce.order.cancelled` | any cancel (a paid order also gets `refunded`), or reservation expiry | `reason` = `CUSTOMER_CANCELLED` / `RESERVATION_EXPIRED` |
| `commerce.order.refunded` | paid order cancelled, or return completed | `reason` = `ORDER_CANCELLED` / `RETURN_COMPLETED`, `returnId` |
| `commerce.return.approved` | merchant approves a return | `returnId` |
| `commerce.order.fulfilled` | merchant completes fulfilment (additive) | – |

Envelope (blueprint §4):

```json
{
  "eventId": "0b8e5c9e-4a51-4c35-9f0e-6b1d2a7d8c11",
  "eventType": "commerce.order.paid",
  "version": 1,
  "occurredAt": "2026-12-18T09:30:00.123Z",
  "source": "commerce-service",
  "correlationId": "c0ffee-1234",
  "aggregateType": "ORDER",
  "aggregateId": "42",
  "customerUserId": 900,
  "payload": {
    "orderId": 42, "orderNumber": "ORD-...", "sellerId": 501, "customerUserId": 900,
    "amount": 180.0000, "currency": "INR"
  }
}
```

Delivery is at-least-once: consumers must de-duplicate on `eventId`. Failed sends back off
`pollMs * 2^attempts` (capped at 5 min) and become `FAILED` after `commerce.events.outbox-max-attempts`.

**Consumed:** nothing. `wallet.refund.completed` is intentionally not consumed because refunds are synchronous HTTP
calls whose outcome is known before the order transaction commits, so no DLT is configured either.

---

## 5. Configuration

| Property / env | Default (dev) | Notes |
|---|---|---|
| `DB_URL` | `jdbc:mysql://127.0.0.1:3307/commerce?...` | |
| `DB_USERNAME` / `DB_PASSWORD` | `commerce_svc` / `finflow` | no defaults in `prod` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | |
| `COMMERCE_EVENTS_KAFKA_ENABLED` | `true` | `false` keeps events in the outbox and logs them |
| `IDENTITY_JWKS_URL` | `http://localhost:18081/.well-known/jwks.json` | |
| `WALLET_BASE_URL` | `http://localhost:18082` | |
| `PAYMENT_PROVIDER` | `wallet` | `simulated` for local runs |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / empty | category cache |
| `FINFLOW_OUTBOX_POLL_MS` | `500` | outbox relay interval |
| `TRACING_SAMPLING_PROBABILITY` | `0.1` | Brave/Micrometer tracing |

Profiles: `local` (loopback only, JWT validation off, simulated payment, no Kafka), `docker` (compose hostnames),
`prod` (every endpoint/secret must come from env, Swagger UI off). Logs carry `[app,traceId,correlationId]`.
Incoming `X-Correlation-Id` is validated and echoed (a new UUID is generated when absent).

---

## 6. Run

```bash
# whole platform
docker compose up -d --build commerce-service

# standalone against compose MySQL/Kafka/Redis
cd commerce-service
mvn -s ../maven-settings.xml spring-boot:run

# no identity/wallet/kafka needed (simulated payment, user 1 in org 10)
mvn -s ../maven-settings.xml spring-boot:run -Dspring-boot.run.profiles=local
```

Swagger UI: <http://localhost:18083/swagger-ui.html> (click **Authorize** and paste the access token).
Postman: [`postman/commerce-service.postman_collection.json`](postman/commerce-service.postman_collection.json).

Docker image: multi-stage, runs as uid `10001`, `HEALTHCHECK` on `/actuator/health`.

---

## 7. Test

```bash
mvn -s ../maven-settings.xml test      # unit + H2 Spring tests (Flyway off, ddl create-drop)
mvn -s ../maven-settings.xml verify    # + *IT via Failsafe (Testcontainers MySQL 8.4 + Kafka; skipped without Docker)
```

`CommercePersistenceIT` applies `V1__baseline.sql` to real MySQL, lets Hibernate validate every entity against it,
places an order and asserts the outbox envelope and its delivery to `commerce.events`.

---

## 8. High-level design

```mermaid
flowchart LR
    GW[api-gateway :18080] -->|Bearer JWT, X-Correlation-Id| CS
    subgraph CS[commerce-service :18083]
        F[CorrelationIdFilter / JwtAuthFilter] --> C[REST controllers]
        C --> S[Application services]
        S --> R[(JPA repositories)]
        S --> PG[WalletPaymentGateway<br/>Retry + CircuitBreaker]
        S --> OB[Outbox publisher]
        RL[DomainEventOutboxRelay<br/>@Scheduled] --> KP[Kafka producer]
    end
    R --> DB[(MySQL schema commerce)]
    OB --> DB
    RL --> DB
    S --> RD[(Redis category cache)]
    PG -->|HTTP + Idempotency-Key| WS[wallet-service :18082]
    F -->|JWKS| IS[identity-service :18081]
    KP --> K[[Kafka commerce.events]]
    K --> NS[notification-service and other consumers]
```

## 9. Low-level design

```mermaid
flowchart TB
    subgraph api
        CustomerCatalogueController & CartController & CustomerOrderController & CustomerReturnController
        MerchantCategoryController & MerchantProductController & MerchantCouponController & MerchantOrderController & MerchantReturnController
    end
    subgraph application
        CatalogueService & CartService & CouponService
        CommerceService --> OrderPlacementService
        CommerceService --> PaymentSettlementService
        CommerceService --> OrderCancelService
        ReturnService
        ReservationExpiryService & AbandonedCartCleanupService
    end
    subgraph crosscutting
        AuditService & CallerContext & GlobalExceptionHandler & Problems & Masking & CursorPage
    end
    subgraph integration
        OutboxCommerceEventPublisher --> DomainEventOutboxRepository
        DomainEventOutboxRelay --> DomainEventTransport
        DomainEventTransport -.-> KafkaCommerceEventPublisher
        DomainEventTransport -.-> LoggingCommerceEventPublisher
        PaymentGateway -.-> WalletPaymentGateway
        PaymentGateway -.-> MockPaymentGateway
    end
    CustomerOrderController & MerchantOrderController --> CommerceService
    CartController --> CartService --> OrderPlacementService
    CustomerReturnController & MerchantReturnController --> ReturnService
    OrderPlacementService & PaymentSettlementService & OrderCancelService & ReturnService --> OutboxCommerceEventPublisher
    OrderPlacementService & PaymentSettlementService & OrderCancelService & ReturnService --> AuditService
    PaymentSettlementService --> PaymentGateway
```

### ER diagram

```mermaid
erDiagram
    categories ||--o{ products : "category_id"
    carts ||--o{ cart_items : "cart_id"
    orders ||--o{ order_items : "order_id"
    orders ||--o| payment_outbox : "order_id"
    orders ||--o{ return_requests : "order_id"
    orders ||--o{ idempotency_keys : "order_id"
    orders ||--o{ domain_event_outbox : "aggregate_key"
    orders ||--o{ audit_log : "resource_id"

    categories {
        bigint category_id PK
        bigint organisation_id
        varchar name
        varchar slug
    }
    products {
        bigint product_id PK
        bigint organisation_id
        bigint category_id FK
        varchar name
        decimal unit_price
        int available_quantity
        varchar status
        bigint version
    }
    coupons {
        bigint coupon_id PK
        bigint organisation_id
        varchar code
        decimal percent_off
        bit active
        datetime expires_at
    }
    carts {
        bigint cart_id PK
        bigint customer_user_id
        bigint organisation_id
        datetime updated_at
        bigint version
    }
    cart_items {
        bigint cart_item_id PK
        bigint cart_id FK
        bigint product_id
        int quantity
    }
    orders {
        bigint order_id PK
        bigint organisation_id
        bigint customer_user_id
        varchar order_number UK
        varchar status
        decimal total_amount
        char currency_code
        decimal discount_amount
        varchar coupon_code
        bigint payment_wallet_id
        bigint payment_transaction_id
        datetime created_at
        bigint version
    }
    order_items {
        bigint order_item_id PK
        bigint order_id FK
        bigint product_id
        varchar product_name_snapshot
        decimal unit_price_snapshot
        int quantity
    }
    payment_outbox {
        bigint id PK
        bigint order_id UK
        varchar status
        int attempts
        varchar last_error
        datetime updated_at
    }
    return_requests {
        bigint return_id PK
        bigint order_id FK
        bigint customer_user_id
        varchar reason
        varchar status
        datetime created_at
        bigint version
    }
    idempotency_keys {
        varchar idempotency_key PK
        bigint customer_user_id
        bigint order_id
        varchar request_hash
    }
    domain_event_outbox {
        bigint id PK
        varchar event_id UK
        varchar event_type
        varchar aggregate_key
        text payload
        varchar status
        int attempts
        datetime next_attempt_at
    }
    audit_log {
        bigint id PK
        varchar actor
        varchar action
        varchar resource_type
        varchar resource_id
        varchar result
        varchar correlation_id
        datetime created_at
    }
```

All money columns are `DECIMAL(19,4)` (rounding `HALF_EVEN`); wallet calls send amounts at scale 2.
Timestamps are UTC `DATETIME(6)`.

---

## 10. Known limitations

- `CommerceMaintenanceJob` schedules reservation expiry, abandoned-cart cleanup and payment recovery under ShedLock.
- Single currency per order (`INR` by default); no FX.
- A completed return still refunds the whole order. The wallet API can take a smaller amount; commerce does not expose partial returns yet.
- Uncertain charges stay `ACTION_REQUIRED` until `/pay`, the recovery job sees the capture, or the reservation expires.
  A capture that arrives after expiry is refunded through the internal wallet API.
- Category cache entries are evicted on writes from this instance only (Redis TTL 10 min bounds staleness).
- Audit rows live in the service database; they are not yet shipped to a central audit store.
