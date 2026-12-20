# FinFlow microservices

## Quick start: Docker only

A fresh clone needs only Docker Desktop (or Docker Engine with Compose v2) and internet access for the first build. Java, Maven, Node and bash are not needed on the machine: secrets, builds and runtimes all happen in containers.

```bash
./start.sh        # Linux, macOS, Git Bash
start.cmd         # Windows Command Prompt or PowerShell
```

The first run builds every image (10 to 20 minutes). Then open http://localhost:8080. The staff login is `BOOTSTRAP_EMPLOYEE_EMAIL` / `BOOTSTRAP_EMPLOYEE_PASSWORD` in the generated `.env`. Stop with `docker compose --profile apps down` (add `-v` to wipe all data). Give Docker at least 8 GB of memory.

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
| `infra` | MySQL init, Kafka topics, Prometheus, Grafana |
| `scripts` | Start infrastructure or one service |
| `docker-compose.yml` | All nine services together |
| `support` | Design notes and the combined Postman collection. The platform runs without this folder |

Inside a service, Java packages follow the business capability (`ledger`, `card`, `loan`, `order`), not a second copy of the service name.

## Run one service

From Git Bash at the repository root, start infrastructure once, then start the service you want. Repeat the second command in another terminal for each extra service.

```bash
./scripts/run-infra.sh
./scripts/run-service.sh identity-service
./scripts/run-service.sh banking-service
```

Allowed names: `api-gateway`, `identity-service`, `wallet-service`, `commerce-service`, `notification-service`, `banking-service`, `credit-service`, `chat-service`, `streaming-service`.

The scripts create the ignored `.env` file. Local ports are MySQL 3307, Redis 6379, Kafka 9092, and Mailpit 8025.

## One system, four products

Everyone uses the same login. The gateway is the only door. The map is [support/docs/architecture/SYSTEM_MAP.md](support/docs/architecture/SYSTEM_MAP.md).

| Product | Services | Money |
|---|---|---|
| Bank | Banking and credit | Bank ledger. Cards and loans post onto it |
| Shop | Commerce and wallet | Wallet. Checkout does not spend the savings account |
| Chat | Chat | None |
| Watch | Streaming | None. Video bytes go to a Docker volume, or to MinIO with `STREAM_STORAGE=minio` and `--profile minio` |

Deposits, external transfers, the credit bureau, and the card network are simulated. No real payment rail is called. The inbox is notification-service. It is not a separate product.

| Command | What starts |
|---|---|
| `./scripts/run-bank.sh` | Gateway, identity, wallet, notifications, banking, credit |
| `./scripts/run-commerce.sh` | Gateway, identity, wallet, notifications, commerce |
| `./scripts/run-all.sh` | All nine services and the web app |

## Run all services together

`./start.sh` (above) or `./scripts/run-all.sh` both run `docker compose --profile apps up -d --build`. The web app is `http://localhost:8080`, the gateway `http://localhost:18080`. Direct service ports are in the table above.

On a laptop that cannot build nine images, run the services as small JVMs on the host instead. This builds the jars, starts the infrastructure, and waits until every service is healthy. Logs go to `.data/logs`.

```bash
./scripts/run-local-stack.sh          # add --skip-build after the first run; --stop to stop
cd web-app && npm install && npm run dev   # http://localhost:5173
```

See [web-app/README.md](web-app/README.md) for the screens and the browser test.

## Test the APIs

Each service has its own collection under `<service>/postman`. The combined collection, which calls every platform service through the gateway, is [support/postman/README.md](support/postman/README.md).

## Which document to read

| Question | Document |
|---|---|
| How do I start a service? | This file, then that service's `README.md` |
| What does this service own? | `<service>/README.md` |
| How do the services fit together? | [support/docs/architecture/SYSTEM_MAP.md](support/docs/architecture/SYSTEM_MAP.md), then [support/docs/SERVICE_CATALOG.md](support/docs/SERVICE_CATALOG.md) |
| Where is everything else? | [support/README.md](support/README.md) |
