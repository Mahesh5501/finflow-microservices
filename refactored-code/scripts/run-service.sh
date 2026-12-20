#!/usr/bin/env bash
# Run one FinFlow service on the host JVM against the Compose infrastructure
# (start it first with ./scripts/run-infra.sh). Credentials come from .env.
# Usage: ./scripts/run-service.sh <service-directory-name>
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

ALLOWED='api-gateway|identity-service|banking-service|credit-service|wallet-service|commerce-service|notification-service|chat-service|streaming-service'

SERVICE="${1:-}"
if [[ -z "$SERVICE" || ! "$SERVICE" =~ ^($ALLOWED)$ ]]; then
  echo "Usage: $0 <$ALLOWED>"
  exit 1
fi

if [[ ! -f "$ROOT/.env" ]]; then
  echo "Missing .env — run ./scripts/init-env.sh first."
  exit 1
fi
set -a
# shellcheck disable=SC1091
source "$ROOT/.env"
set +a

db_for() {
  case "$1" in
    identity-service)         echo "identity identity_svc ${IDENTITY_DB_PASSWORD}" ;;
    banking-service)          echo "account account_svc ${ACCOUNT_DB_PASSWORD}" ;;
    credit-service)          echo "credit lending_svc ${LENDING_DB_PASSWORD}" ;;
    wallet-service)           echo "wallet wallet_svc ${WALLET_DB_PASSWORD}" ;;
    commerce-service)         echo "commerce commerce_svc ${COMMERCE_DB_PASSWORD}" ;;
    notification-service)     echo "notification notification_svc ${NOTIFICATION_DB_PASSWORD}" ;;
    chat-service)             echo "chat chat_svc ${CHAT_DB_PASSWORD}" ;;
    streaming-service)        echo "stream stream_svc ${STREAM_DB_PASSWORD}" ;;
    *)                        echo "" ;;
  esac
}

read -r SCHEMA DB_USER DB_PASS <<<"$(db_for "$SERVICE")"
if [[ -n "${SCHEMA:-}" ]]; then
  export DB_URL="jdbc:mysql://localhost:3307/${SCHEMA}"
  export DB_USERNAME="$DB_USER" DB_PASSWORD="$DB_PASS"
  export SPRING_DATASOURCE_URL="$DB_URL" SPRING_DATASOURCE_USERNAME="$DB_USER" SPRING_DATASOURCE_PASSWORD="$DB_PASS"
fi
export KAFKA_BOOTSTRAP_SERVERS=localhost:9092 SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9092
export IDENTITY_JWKS_URL=http://localhost:18081/.well-known/jwks.json
export MAIL_HOST=localhost MAIL_PORT=1025 REDIS_HOST=localhost
export DOCUMENT_STORAGE_DIR="${DOCUMENT_STORAGE_DIR:-$ROOT/.data/documents}"
export STREAM_STORAGE_DIR="${STREAM_STORAGE_DIR:-$ROOT/.data/stream-objects}"
if [[ "$SERVICE" == "streaming-service" ]]; then
  export STREAM_STORAGE="${STREAM_STORAGE:-local}"
  export MINIO_ENDPOINT="${MINIO_ENDPOINT:-http://localhost:9000}"
  export STREAM_KAFKA_ENABLED="${STREAM_KAFKA_ENABLED:-true}"
fi
if [[ "$SERVICE" == "chat-service" ]]; then
  export CHAT_PRESENCE="${CHAT_PRESENCE:-redis}"
  export CHAT_REDIS_URI="${CHAT_REDIS_URI:-redis://localhost:6379}"
  export CHAT_KAFKA_ENABLED="${CHAT_KAFKA_ENABLED:-true}"
fi

if [[ -f "$ROOT/finflow-env.sh" ]]; then
  # shellcheck disable=SC1091
  source "$ROOT/finflow-env.sh"
fi

echo "Starting $SERVICE (Java=$(java -version 2>&1 | head -1))"
cd "$ROOT/$SERVICE"
# FINFLOW_RUN_MODE=jar runs the packaged jar (mvn package first): one JVM per service instead of two.
if [[ "${FINFLOW_RUN_MODE:-maven}" == "jar" ]]; then
  JAR="$(ls target/*.jar 2>/dev/null | grep -v -- '-plain\.jar$' | head -1)"
  [[ -n "$JAR" ]] || { echo "No jar in $SERVICE/target; run mvn package first."; exit 1; }
  # shellcheck disable=SC2086
  exec java ${SERVICE_JAVA_OPTS:-} -jar "$JAR"
fi
exec mvn -q -s "$ROOT/maven-settings.xml" spring-boot:run
