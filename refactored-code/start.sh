#!/usr/bin/env sh
# Start the full stack, or infrastructure plus one app. Use --stop to stop the stack.
set -eu
cd "$(dirname "$0")"

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running. Start Docker Desktop (or the Docker service) and try again."
  exit 1
fi

if [ "${1:-}" = "--stop" ]; then
  if [ "$#" -ne 1 ]; then
    echo "Usage: ./start.sh [service-name|--stop]"
    exit 1
  fi
  containers=$(docker ps -q --filter "label=com.docker.compose.project=finflow")
  if [ -z "$containers" ]; then
    echo "No running FinFlow containers."
    exit 0
  fi
  for container in $containers; do
    docker stop "$container" >/dev/null
  done
  echo "Stopped running FinFlow containers. Data volumes were preserved."
  exit 0
fi

if [ "$#" -gt 1 ]; then
  echo "Usage: ./start.sh [service-name|--stop]"
  exit 1
fi

service="${1:-}"
services="identity-service wallet-service banking-service credit-service commerce-service notification-service chat-service streaming-service api-gateway web-app"
if [ -n "$service" ]; then
  case " $services " in
    *" $service "*) ;;
    *)
      echo "Unknown service: $service"
      echo "Choose one of: $services"
      exit 1
      ;;
  esac
fi

echo "Ensuring local .env settings exist"
docker run --rm --user "$(id -u):$(id -g)" -v "$(pwd):/w" -w /w bash:5.2 bash init-env.sh

echo "Starting shared infrastructure..."
docker compose --env-file .env -p finflow -f infrastructure/docker-compose.yml up -d --wait --wait-timeout 180

if [ -n "$service" ]; then
  selected_services="$service"
else
  selected_services="$services"
fi

for app in $selected_services; do
  echo "Starting $app..."
  docker compose --env-file .env -p finflow -f "$app/docker-compose.yml" up -d --build --wait --wait-timeout 180
done

if [ -z "$service" ]; then
  echo
  echo "FinFlow is running:  http://localhost:8080"
  echo "Staff sign-in:       BOOTSTRAP_EMPLOYEE_EMAIL / BOOTSTRAP_EMPLOYEE_PASSWORD in .env"
  echo "Emails (Mailpit):    http://localhost:8025"
else
  echo "$service is running. Start any required peer with: ./start.sh <service-name>"
fi
