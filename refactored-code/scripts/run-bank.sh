#!/usr/bin/env bash
# Banking system only: identity, accounts, wallet, cards, loans, notifications, gateway.
# Commerce is not started. Infrastructure (MySQL, Redis, Kafka, Mailpit) always starts.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

[[ -f .env ]] || ./scripts/init-env.sh

docker compose --profile bank up -d --build
docker compose --profile bank ps

cat <<EOF

Bank gateway  http://localhost:18080
Identity      http://localhost:18081
Wallet        http://localhost:18082
Notifications http://localhost:18084
Banking       http://localhost:18085
Credit        http://localhost:18086
Mailpit       http://localhost:8025

Simulated bank journey (no real money moves):
  1. Register and verify in identity, then log in.
  2. Open a savings account (KYC must be active).
  3. Deposit, transfer, or send an external transfer. Responses include simulated=true.
  4. Read the statement.
  5. Apply for a card or a loan in credit-service. Card spend and loan money settle through banking-service.

Stop          docker compose --profile bank down
EOF
