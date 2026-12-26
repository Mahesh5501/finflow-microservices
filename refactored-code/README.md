# FinFlow microservices

## Quick start: Docker only

A fresh clone needs only Docker Desktop (or Docker Engine with Compose v2) and internet access for the first build. Java, Maven, Node and bash are not needed on the machine: secrets, builds and runtimes all happen in containers.

```bash
./start.sh                  # Linux, macOS, Git Bash
start.cmd                   # Windows Command Prompt or PowerShell
./start.sh identity-service # infrastructure + one app only
start.cmd identity-service
./start.sh --stop           # stop FinFlow containers; keep data
```

With no service argument, the launcher builds and starts the full stack. With a service name, it starts shared infrastructure and only that app; start any required peer with another `start.sh <service-name>` command. The first full build takes 10–20 minutes. Open http://localhost:8080; staff bootstrap credentials are in the generated `.env`. `--stop` stops running FinFlow containers without removing containers or data volumes. Give Docker at least 8 GB of memory for the full stack.

## Develop

FinFlow uses Java 21, Spring Boot, Maven and a shared local Compose stack. Nine services are independent Maven projects. Shared correlation-id and money rules live in `finflow-common`. Install that library once before building a service that depends on it:

```bash
cd finflow-common && mvn -B -DskipTests install
```

## Layout

Each service folder is one deployable application: `pom.xml`, `Dockerfile`, `src`, `README.md`, and `postman`. Runtime support stays next to them.

| Path | Role |
|---|---|
| `api-gateway` | Edge. Port 18080 |
| `identity-service` | Users, organisations, tokens. Port 18081 |
| `wallet-service` | Wallets. Port 18082 |
| `commerce-service` | Catalogue, carts, orders. Port 18083 |
| `notification-service` | Inbox. Port 18084 |
| `banking-service` | Bank accounts and the general ledger. Port 18085 |
| `credit-service` | Cards, billing, disputes, loans. Port 18086 |
| `chat-service` | Direct chat and live delivery. Port 18087 |
| `streaming-service` | Video catalogue and playback. Port 18088 |
| `finflow-common` | Shared library. Not a running service |
| `web-app` | React web app for every product. Container port 8080 (nginx), dev port 5173. Talks only to the gateway |
| `infrastructure/docker-compose.yml` | Shared MySQL, Redis, Kafka, Mailpit; optional Prometheus and Grafana |
| `<service>/docker-compose.yml` | One independently launchable app on the shared network |
| `start.sh`, `start.cmd` | Start all apps, start one app, or stop the running stack |
| `init-env.sh` | Internal launcher helper that creates local secrets on first start |
| `support` | Design notes and the combined Postman collection. The platform runs without this folder |

Inside a service, Java packages follow the business capability (`ledger`, `card`, `loan`, `order`), not a second copy of the service name.

## Shared infrastructure

`kafka-init` is a one-shot setup container, not another application service. It creates the Kafka topics and dead-letter topics required by the platform; the broker has automatic topic creation disabled. MinIO is different: it is an optional profile for streaming storage. Streaming defaults to its persistent local Docker volume, so MinIO does not start in the normal stack.

Prometheus and Grafana are also opt-in so the default stack uses fewer resources. After `.env` has been created by either launcher, start monitoring from the repository root with:

```bash
docker compose --env-file .env -p finflow --profile observability -f infrastructure/docker-compose.yml up -d prometheus grafana
```

The existing Prometheus scrape/alert files and Grafana provisioning/dashboard files are loaded when this profile is enabled.

## Run a selected app

The same launcher starts shared infrastructure and the selected app. App-to-app peers remain independent, so launch each required peer explicitly.

```bash
./start.sh identity-service
./start.sh banking-service
```

Use any app name from the layout table. The launcher creates or updates the ignored `.env`; local infrastructure ports are MySQL 3307, Redis 6379, Kafka 9092, and Mailpit 8025.

## One system, four products

Everyone uses the same login. The gateway is the only door. The map is [support/docs/architecture/SYSTEM_MAP.md](support/docs/architecture/SYSTEM_MAP.md).

| Product | Services | Money |
|---|---|---|
| Bank | Banking and credit | Bank ledger. Cards and loans post onto it |
| Shop | Commerce and wallet | Wallet. Checkout does not spend the savings account |
| Chat | Chat | None |
| Watch | Streaming | None. Video bytes go to a Docker volume by default. For MinIO, set `STREAM_STORAGE=minio` in `.env`, then run `docker compose --env-file .env -p finflow --profile minio -f infrastructure/docker-compose.yml up -d minio` |

Deposits, external transfers, the credit bureau, and the card network are simulated. No real payment rail is called. The inbox is notification-service. It is not a separate product.

Start the full platform with `./start.sh` or `start.cmd`. The gateway is at http://localhost:18080; the web app is at http://localhost:8080. For web hot reload, use `cd web-app && npm install && npm run dev` after starting the needed backend apps.

See [web-app/README.md](web-app/README.md) for the screens and the browser test.

## Test the APIs

Service-specific Postman collections are available for selected services. The existing combined seven-service workflow is documented in [support/postman/README.md](support/postman/README.md).

## Which document to read

| Question | Document |
|---|---|
| How do I start a service? | This file, then that service's `README.md` |
| What does this service own? | `<service>/README.md` |
| How do the services fit together? | [support/docs/architecture/SYSTEM_MAP.md](support/docs/architecture/SYSTEM_MAP.md), then [support/docs/SERVICE_CATALOG.md](support/docs/SERVICE_CATALOG.md) |
| Where is everything else? | [support/README.md](support/README.md) |
