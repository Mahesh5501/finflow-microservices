# Support material

Nothing in this folder is required to start a service. Deleting `support` leaves each service able to run on its own, and leaves Docker Compose able to run them together. Each service keeps its own `README.md` and `postman` collection next to its source.

## Read these first

| Document | Use it for |
|---|---|
| [../README.md](../README.md) | Start one service, the bank, or the shop |
| `<service>/README.md` | What that service owns, its API, and how to run it |
| `<service>/postman/` | Call that service on its own port |
| [postman/README.md](postman/README.md) | Call all seven services through the gateway |

## Current design

| Document | Use it for |
|---|---|
| [docs/SERVICE_CATALOG.md](docs/SERVICE_CATALOG.md) | Who owns which business |
| [docs/SERVICE_DEPENDENCIES.md](docs/SERVICE_DEPENDENCIES.md) | Who calls whom |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | End-to-end workflows |
| [docs/SCALE_100M_DAU.md](docs/SCALE_100M_DAU.md) | How commerce and banking are shaped for large traffic |
| [docs/architecture/PLATFORM_BLUEPRINT.md](docs/architecture/PLATFORM_BLUEPRINT.md) | API and event contract |
| [docs/architecture/HLD.md](docs/architecture/HLD.md) | High-level design |
| [docs/architecture/LLD.md](docs/architecture/LLD.md) | Low-level design |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Technical decisions |
| [DATABASE_DESIGN.md](DATABASE_DESIGN.md) | Schema ownership |
| [docs/PERMISSIONS.md](docs/PERMISSIONS.md) | Permission names |
| [docs/DEVELOPMENT_WORKFLOW.md](docs/DEVELOPMENT_WORKFLOW.md) | How a development session is recorded |
| [docs/system-design/README.md](docs/system-design/README.md) | Topic notes on ledgers, sagas, and tokens. Learning material, not a build checklist |

## Older notes

| Document | Use it for |
|---|---|
| [notes/](notes) | Package maps and diagrams that used to live inside service folders. Prefer the service README when they disagree |
| [PROJECT_STATUS.md](PROJECT_STATUS.md) | Session log. Trust the newest checkpoint at the top |
| [AGENTS.md](AGENTS.md), [CLAUDE.md](CLAUDE.md) | Instructions for coding agents |
