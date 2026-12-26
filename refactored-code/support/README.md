# Support index

This folder contains documentation and API-testing material; applications do not need it to run.

For current launch commands, start with the [repository README](../README.md).

## What's here

| Path | Purpose |
|---|---|
| [docs/](docs) | Current architecture, service ownership, database mappings, decisions, permissions, and system-design learning notes |
| [docs/services/](docs/services) | Optional detailed gateway and Commerce guides |
| [postman/](postman) | Combined seven-service workflow and shared Postman environment |
| [PROJECT_STATUS.md](PROJECT_STATUS.md) | Current verification status and next work |
| [archive/PROJECT_HISTORY.md](archive/PROJECT_HISTORY.md) | Earlier status checkpoints, preserved for reference |
| [AGENTS.md](AGENTS.md), [CLAUDE.md](CLAUDE.md) | Coding-agent guidance; AGENTS.md is canonical |

## Current implementation references

| Question | Document |
|---|---|
| Who owns each service? | [docs/SERVICE_CATALOG.md](docs/SERVICE_CATALOG.md) |
| How do services communicate? | [docs/SERVICE_DEPENDENCIES.md](docs/SERVICE_DEPENDENCIES.md) |
| What does the platform do today? | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), then [docs/architecture/SYSTEM_MAP.md](docs/architecture/SYSTEM_MAP.md) |
| Where are tables and schemas documented? | [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) |
| How are permissions named? | [docs/PERMISSIONS.md](docs/PERMISSIONS.md) |
| How is development work recorded? | [docs/DEVELOPMENT_WORKFLOW.md](docs/DEVELOPMENT_WORKFLOW.md) |
| How do I test the API? | [postman/README.md](postman/README.md) |

## Design and learning material

- [docs/architecture/PLATFORM_DESIGN_REFERENCE.md](docs/architecture/PLATFORM_DESIGN_REFERENCE.md), [HLD.md](docs/architecture/HLD.md), and [LLD.md](docs/architecture/LLD.md) are design references, not current implementation contracts; use [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and the service catalog for actual behavior.
- [docs/system-design/README.md](docs/system-design/README.md) indexes topic notes on ledgers, sagas, tokens, resilience, and operations. These are learning references, not a feature checklist.
- [docs/SCALE_100M_DAU.md](docs/SCALE_100M_DAU.md) contains scale-design notes.

## Optional detailed guides

- [API gateway walkthrough](docs/services/api-gateway/HOW-IT-WORKS.md)
- Commerce: [package map](docs/services/commerce/PACKAGE-STRUCTURE.md), [architecture and flows](docs/services/commerce/COMMERCE_SERVICE_ARCHITECTURE.md), and [refactor inventory](docs/services/commerce/FEATURE-FIRST-REFACTOR.md)
