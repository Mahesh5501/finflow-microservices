#!/usr/bin/env bash
# Start shared infrastructure only (MySQL, Redis, Kafka + topics, Mailpit, Prometheus, Grafana)
# for running services on the host with ./scripts/run-service.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

[[ -f .env ]] || ./scripts/init-env.sh

docker compose up -d mysql redis kafka kafka-init mailpit prometheus grafana
docker compose ps
echo "Infra ready: MySQL :3307 | Redis :6379 | Kafka :9092 | Mailpit :8025 | Prometheus :9090 | Grafana :3000"
