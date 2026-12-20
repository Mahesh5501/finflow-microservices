#!/usr/bin/env bash
# Both systems: simulated bank and commerce.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

[[ -f .env ]] || ./scripts/init-env.sh
./scripts/init-env.sh

docker compose --profile apps up -d --build
docker compose --profile apps ps

cat <<EOF

Gateway       http://localhost:18080   (bank and shop)
Identity      http://localhost:18081
Wallet        http://localhost:18082
Commerce      http://localhost:18083
Notifications http://localhost:18084
Banking       http://localhost:18085
Credit        http://localhost:18086
Chat          http://localhost:18087
Streaming     http://localhost:18088
MinIO console http://localhost:9001
Mailpit       http://localhost:8025
Prometheus    http://localhost:9090
Grafana       http://localhost:3000    (credentials in .env)

Bank only     ./scripts/run-bank.sh
Shop only     ./scripts/run-commerce.sh
Stop          docker compose --profile apps down
EOF
