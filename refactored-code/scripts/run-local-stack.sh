#!/usr/bin/env bash
# All nine services on the host JVM (small heaps) against the Compose infrastructure,
# for laptops that cannot build and run nine images. Logs go to .data/logs/<service>.log.
# Usage: ./scripts/run-local-stack.sh [--skip-build] | --stop
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SERVICES=(identity-service wallet-service banking-service credit-service commerce-service
          notification-service chat-service streaming-service api-gateway)
PIDS="$ROOT/.data/local-stack.pids"
LOGS="$ROOT/.data/logs"
mkdir -p "$LOGS"

port_for() {
  case "$1" in
    api-gateway) echo 18080 ;; identity-service) echo 18081 ;; wallet-service) echo 18082 ;;
    commerce-service) echo 18083 ;; notification-service) echo 18084 ;; banking-service) echo 18085 ;;
    credit-service) echo 18086 ;; chat-service) echo 18087 ;; streaming-service) echo 18088 ;;
  esac
}

if [[ "${1:-}" == "--stop" ]]; then
  [[ -f "$PIDS" ]] && while read -r pid; do kill "$pid" 2>/dev/null || true; done <"$PIDS"
  rm -f "$PIDS"
  echo "Stopped local services (infra is still running: docker compose stop)."
  exit 0
fi

[[ -f .env ]] || ./scripts/init-env.sh
docker compose up -d mysql redis kafka kafka-init mailpit
until [[ "$(docker inspect -f '{{.State.Health.Status}}' finflow-mysql 2>/dev/null)" == "healthy" ]]; do sleep 3; done

if [[ "${1:-}" != "--skip-build" ]]; then
  (cd finflow-common && mvn -q -B -s "$ROOT/maven-settings.xml" -DskipTests install)
  for s in "${SERVICES[@]}"; do
    echo "Building $s"
    (cd "$s" && mvn -q -B -s "$ROOT/maven-settings.xml" -DskipTests package)
  done
fi

: >"$PIDS"
for s in "${SERVICES[@]}"; do
  FINFLOW_RUN_MODE=jar SERVICE_JAVA_OPTS="${SERVICE_JAVA_OPTS:--Xmx256m -XX:+UseSerialGC -XX:TieredStopAtLevel=1}" \
    nohup ./scripts/run-service.sh "$s" >"$LOGS/$s.log" 2>&1 &
  echo $! >>"$PIDS"
  # identity publishes the JWKS every other service needs to validate tokens.
  [[ "$s" == "identity-service" ]] && sleep 20
done

echo "Waiting for health (logs in $LOGS)"
for s in "${SERVICES[@]}"; do
  port="$(port_for "$s")"
  for _ in $(seq 1 90); do
    if curl -fs "http://localhost:$port/actuator/health" >/dev/null 2>&1; then
      echo "  $s :$port UP"
      continue 2
    fi
    sleep 2
  done
  echo "  $s :$port NOT UP - see $LOGS/$s.log"
done
echo "Gateway http://localhost:18080 · web app: cd web-app && npm install && npm run dev · stop: $0 --stop"
