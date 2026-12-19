# api-gateway

Public entry for both FinFlow systems. It checks access tokens, limits traffic, and forwards `/api/v1` calls. It does not own users, wallets, bank accounts, cards, or orders.

| | |
|---|---|
| Port | `18080` |
| Package | `com.finflow.apigateway` |
| Stack | Java 21, Spring Cloud Gateway (WebFlux), Redis rate limits, Resilience4j |
| Depends on | identity-service JWKS, Redis, and the downstream service for the path you call |

## Routes

The wallet route is listed before identity and commerce. `/api/v1/users/{id}/wallet` and `/api/v1/customer/wallet/**` therefore go to the wallet, not to identity or the shop.

| Route | Paths | Service |
|---|---|---|
| `identity` | `/api/v1/auth/**`, `/api/v1/users/**`, `/api/v1/orgs/**`, `/api/v1/customers/**`, `/api/v1/kyc/**`, admin user/customer/KYC paths, `/.well-known/jwks.json` | identity-service `:18081` |
| `wallet` | `/api/v1/wallets/**`, `/api/v1/customer/wallet/**`, `/api/v1/users/*/wallet`, `/api/v1/admin/wallets/**` | wallet-service `:18082` |
| `commerce` | `/api/v1/customer/**`, `/api/v1/merchant/**`, `/api/v1/health/**` | commerce-service `:18083` |
| `notification` | `/api/v1/notifications/**`, `/api/v1/admin/notifications/**` | notification-service `:18084` |
| `banking` | `/api/v1/accounts/**`, `/api/v1/transactions/**`, `/api/v1/transfers/**`, `/api/v1/journals/**`, admin account and ledger paths | banking-service `:18085` |
| `credit` | `/api/v1/cards/**`, `/api/v1/loans/**`, statements, disputes, card and loan applications, related admin paths | credit-service `:18086` |

Protected `/api/v1` calls need `Authorization: Bearer`. Login, registration, and the JWKS document are public. The destination service still checks permissions and ownership.

GET routes may retry. POST routes are not retried. If a circuit opens, the gateway returns its own fallback JSON.

## Run

Install the shared library once, start infrastructure, then start the gateway:

```bash
cd finflow-common && mvn -B -DskipTests install
./scripts/run-infra.sh
./scripts/run-service.sh api-gateway
```

Health is `http://localhost:18080/actuator/health`. A routed call also needs that target service running. Start the bank with `./scripts/run-bank.sh`, the shop with `./scripts/run-commerce.sh`, or both with `./scripts/run-all.sh`.

## Postman

- Direct collection: [postman/api-gateway.postman_collection.json](postman/api-gateway.postman_collection.json)
- Collection notes: [postman/README.md](postman/README.md)
- All seven services through this gateway: [../support/postman/README.md](../support/postman/README.md)

## Limits

Redis rate limiting allows traffic when Redis is down. The size check uses `Content-Length` and does not cap a chunked body. Prometheus is open on the local network. This gateway is for the local simulation, not a public production edge.

A longer explanation of filters and failure cases is in [../support/notes/api-gateway/HOW-IT-WORKS.md](../support/notes/api-gateway/HOW-IT-WORKS.md).
