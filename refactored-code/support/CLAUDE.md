# CLAUDE.md

This file provides guidance to Claude Code when working with code in this repository. Follow [AGENTS.md](AGENTS.md) as the canonical working-rules document.

## Architecture Overview

FinFlow is a **Java 21 / Spring Boot 3.5.6** platform of **7 independent Maven services** plus the **`finflow-common`** library (no root aggregator). Install the library with `mvn -B -DskipTests install` inside `finflow-common` before building a service.

### Platform services (Compose `apps` profile or host JVM)
- **`api-gateway`** (`18080`): WebFlux edge gateway, JWT/JWKS validation, Redis rate limiting, Resilience4j circuit breakers, CORS, correlation IDs.
- **`identity-service`** (`18081`): Users, KYC/customer status, organisations/memberships, RS256 JWT/JWKS, refresh rotation, Redis rate limiting, audit log.
- **`wallet-service`** (`18082`): Customer wallets, double-entry wallet ledger, P2P transfers, merchant capture/refunds, bank↔wallet Kafka sagas.
- **`commerce-service`** (`18083`): Catalogue, categories, carts, coupons, orders, fulfilment, returns, wallet payment adapter, outbox events.
- **`notification-service`** (`18084`): Customer inbox, delivery lifecycle (`PENDING`/`SENT`/`FAILED`/`DEAD`), preferences, Kafka event ingestion, SMTP/stub channels.
- **`banking-service`** (`18085`): Core banking accounts (SAVINGS/CURRENT), double-entry GL ledger, holds, statements, internal/external transfers, Kafka sagas.
- **`credit-service`** (`18086`): Credit cards (applications, scoring, issuance, activation, PIN, billing, disputes) and personal loans (EMI schedules, disbursement, repayment).

`finflow-common` (`com.finflow.common`) holds `CorrelationIds` and `MoneyAmounts`. It is not a deployable service.

## Common Development Tasks

Each service is an independent **Maven** project (requires Java 21; source `finflow-env.sh` on workstations where Java 8 is default):

```bash
# Start shared local infra (MySQL 8.4, Redis 7.4, Kafka 3.8.1, Mailpit)
./scripts/run-infra.sh

# Run a single service on host JVM
./scripts/run-service.sh <service-dir>

# Build / test inside a service directory
cd <service-dir>
mvn -B test
mvn -B -Dtest=<TestClassName> test
```

See [README.md](README.md), [docs/SERVICE_CATALOG.md](docs/SERVICE_CATALOG.md), and [postman/README.md](postman/README.md) for full details.
