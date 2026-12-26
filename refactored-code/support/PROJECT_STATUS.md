# FinFlow project status

Last assessed: **2026-12-26 (Asia/Calcutta)**.

## Current setup

- Each app has its own Compose file; shared services and configuration are under `infrastructure/`.
- Prometheus and Grafana are opt-in through the `observability` Compose profile; the default stack omits them. MinIO remains optional.
- `start.sh` and `start.cmd` start the full stack or infrastructure plus one app. Use `--stop` to stop the stack without removing data.
- Kafka topic initialization is required because broker auto-creation is disabled. MinIO remains optional; streaming uses a local Docker volume by default.
- All FinFlow containers are currently stopped. No data volumes were removed.

## Support documentation cleanup

- The long-running status log is preserved at [archive/PROJECT_HISTORY.md](archive/PROJECT_HISTORY.md); this file is now the concise current summary.
- Database mappings and the retained service walkthroughs are grouped under `docs/`. Unlinked historical notes and diagrams were removed; `README.md` is the documentation index.
- Local Markdown links in the changed docs were validated, and `git diff --check` passed. This was documentation-only work; no application tests or containers were started.

## Infrastructure simplification (2026-12-26)

- Prometheus and Grafana now start only with the `observability` profile; the default application stack is lighter. The root README documents the opt-in command.
- Removed the unused `infrastructure/grafana/generate-dashboard.py`; Grafana continues to load the checked-in JSON dashboard and provisioning YAML files.
- Compose configuration parsed successfully with and without the profile; service listing confirmed monitoring is absent by default and present with the profile. No containers or application tests were run.

## Support cleanup (2026-12-26)

- Moved the API gateway walkthrough and three linked Commerce guides under `docs/services/`; removed the `reference/` folder.
- Removed unlinked package maps, old identity/wallet learning notes, the historical Commerce class retrospective, unreferenced diagrams, and the destructive local wallet-reset SQL utility.
- Renamed and clarified `PLATFORM_DESIGN_REFERENCE.md`, HLD, and LLD as design references; current implementation facts belong in `docs/ARCHITECTURE.md` and the service catalog.
- No application code changed. Documentation links and whitespace checks are included in the final verification for this cleanup.

## Latest verification

- All ten app images built; the web image's `npm ci` and `npm run build` passed.
- Java 21 suites: **440 passed, 1 failed, 2 skipped**. The Commerce failure is `FeatureWorkflowIntegrationTest.migratedControllersKeepRoutesJsonValidationAndSecurity`, which expected 403 but received 201 for a mocked caller with one organisation ID (`502`) and `commerce:merchant`. The authorization expectation still needs review.
- The final combined Postman run had **20 requests and 22 assertions: 12 passed, 10 failed**. Identity registration, verification, login, and profile passed. Several downstream requests returned 503 near the gateway's 5-second timeout; wallet follow-ups returned 400 because no wallet ID was created.
- The full stack and browser journey were not run because Docker had about 3.7 GiB available, below the README's 8 GB recommendation. Chat, streaming, and web-app were not started; Prometheus and Grafana had been stopped to conserve memory.
- All 11 Compose files parsed; Bash launcher syntax and Git diff whitespace checks passed during the recent launcher/infrastructure changes. No containers were started for those checks.

## Next

- Investigate the gateway timeout and Commerce authorization test mismatch.
- Repeat full-stack/browser verification on a host with enough Docker memory.
- This file is the current summary. Earlier checkpoint detail is preserved in [archive/PROJECT_HISTORY.md](archive/PROJECT_HISTORY.md).
