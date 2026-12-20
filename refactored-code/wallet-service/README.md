# wallet-service

FinFlow's digital wallet service. It owns customer wallets, a double-entry wallet ledger, KYC-tiered limits, P2P wallet transfers, merchant checkout capture/refunds for `commerce-service`, and async bank↔wallet load/unload sagas with `banking-service`.

| | |
|---|---|
| Port | `18082` |
| Database | MySQL schema `wallet` (user `wallet`), migrated by Flyway (`ddl-auto=validate`) |
| Kafka | produces `wallet.events`, `banking.commands`; consumes `banking.events`, `identity.events` |
| Auth | RS256 access JWTs verified via `identity-service` JWKS |
| Package | `com.finflow.wallet` |

> **Simulation notice.** Direct card/UPI wallet top-ups use the built-in `stub` provider. No real payment rail is called.

---

## 1. Key capabilities

- **Double-entry ledger & outbox:** Wallet movements post balanced debit/credit entries and write outbox events atomically within the same local DB transaction.
- **Scoped idempotency:** All money-moving `POST` endpoints require `Idempotency-Key` scoped by `(actor, key, operation, request payload)`.
- **KYC-tiered limits:** Active KYC customers receive higher per-transaction, daily debit, and max-balance caps than restricted (`PENDING_KYC` / unverified) accounts (configurable via `wallet.limits.*`, business day `Asia/Kolkata`).
- **Bank↔wallet sagas:** `load-from-bank` and `unload-to-bank` return `202 Accepted` and coordinate asynchronously with `banking-service` over Kafka (`banking.commands` / `banking.events`), with timeout recovery via `SagaTimeoutJob`.
- **Merchant payments:** Supports order-level capture (`POST /api/v1/wallets/{walletId}/payments`) and capped full/partial refunds (`POST /api/v1/payments/orders/{orderId}/refunds`), plus backward-compatible `/withdrawals` and `/deposits` endpoints for `commerce-service`.

---

## 2. Endpoints

All `/api/**` endpoints require `Authorization: Bearer <access JWT>`.

| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | `/api/v1/wallets` | `wallet:write` | Create wallet (one per customer per currency) |
| GET | `/api/v1/wallets` | `wallet:read` | List caller's wallets (`wallet:manage` may pass `userId`) |
| GET | `/api/v1/wallets/{walletId}` | `wallet:read` | Get wallet by ID (owner or `wallet:manage`) |
| GET | `/api/v1/users/{userId}/wallet` | `wallet:read` | Get user's wallet (`?currency=` optional) |
| GET | `/api/v1/wallets/{walletId}/history` | `wallet:read` | Cursor-paginated ledger postings (`limit`, `cursor`) |
| GET | `/api/v1/wallets/{walletId}/limits` | `wallet:read` | Effective KYC limits and today's usage |
| POST | `/api/v1/wallets/{walletId}/top-ups` | `wallet:write` | `Idempotency-Key` required; simulated card/UPI top-up |
| POST | `/api/v1/wallets/{walletId}/transfers` | `wallet:write` | `Idempotency-Key` required; P2P transfer |
| POST | `/api/v1/wallets/{walletId}/load-from-bank` | `wallet:write` | `Idempotency-Key` required; returns `202 Accepted` saga |
| POST | `/api/v1/wallets/{walletId}/unload-to-bank` | `wallet:write` | `Idempotency-Key` required; returns `202 Accepted` saga |
| GET | `/api/v1/wallets/{walletId}/bank-transfers/{sagaId}` | `wallet:read` | Poll bank↔wallet saga status |
| POST | `/api/v1/wallets/{walletId}/freeze` | `wallet:manage` | Freeze wallet (blocks debits) |
| POST | `/api/v1/wallets/{walletId}/unfreeze` | `wallet:manage` | Unfreeze wallet |
| POST | `/api/v1/wallets/{walletId}/payments` | `wallet:write` | `Idempotency-Key` required; capture merchant order payment |
| GET | `/api/v1/payments/orders/{orderId}` | `wallet:read` / `commerce:merchant` | Get order payment state |
| POST | `/api/v1/payments/orders/{orderId}/refunds` | `wallet:write` / `commerce:merchant` / `wallet:manage` | `Idempotency-Key` required; capped full/partial refund |
| POST | `/api/v1/wallets/{walletId}/withdrawals` | `wallet:write` | Legacy commerce charge (`Idempotency-Key`) |
| POST | `/api/v1/wallets/{walletId}/deposits` | `wallet:write` | Legacy commerce refund (`Idempotency-Key`) |
| GET | `/api/v1/wallets/{walletId}/transactions` | `wallet:read` | Legacy latest 100 transactions (prefer `/history`) |
| GET/POST | `/api/v1/customer/wallet/**` | `wallet:read` / `wallet:write` | Legacy default-currency shopper wallet endpoints |

Other paths:
- Health & metrics: `GET /actuator/health`, `/actuator/info`, `/actuator/prometheus`
- OpenAPI: `/v3/api-docs`, `/swagger-ui.html`

---

## 3. Run & Test

```bash
# Start local infrastructure (MySQL, Redis, Kafka) from repo root
./scripts/run-infra.sh

# Run wallet-service standalone
./scripts/run-service.sh wallet-service

# Run tests (Java 21)
cd wallet-service
mvn -B test
```

## 4. Postman

- Standalone collection: [postman/wallet-service.postman_collection.json](postman/wallet-service.postman_collection.json)
- Collection guide: [postman/README.md](postman/README.md)
- Platform Postman guide: [../support/postman/README.md](../support/postman/README.md)
