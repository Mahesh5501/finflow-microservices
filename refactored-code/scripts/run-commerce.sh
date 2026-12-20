#!/usr/bin/env bash
# Commerce system: shop plus the identity and wallet it needs to take payment.
# The core ledger and credit products are not started.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

[[ -f .env ]] || ./scripts/init-env.sh

docker compose --profile commerce up -d --build
docker compose --profile commerce ps

cat <<EOF

Shop gateway  http://localhost:18080
Identity      http://localhost:18081
Wallet        http://localhost:18082
Commerce      http://localhost:18083
Notifications http://localhost:18084

Checkout pays the wallet. It does not post to the bank ledger.
Start the bank as well with ./scripts/run-bank.sh when you want accounts, cards, and loans.

Stop          docker compose --profile commerce down
EOF
