#!/usr/bin/env sh
# Start the whole FinFlow system (infrastructure, nine services and the web app) with Docker only.
# Nothing else needs to be installed: secrets, builds and runtimes all happen in containers.
# Usage: ./start.sh            stop: docker compose --profile apps down   (add -v to wipe data)
set -eu
cd "$(dirname "$0")"

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running. Start Docker Desktop (or the Docker service) and try again."
  exit 1
fi

if [ ! -f .env ]; then
  echo "Creating .env with random local secrets"
  docker run --rm --user "$(id -u):$(id -g)" -v "$(pwd):/w" -w /w bash:5.2 bash scripts/init-env.sh
fi

echo "Building and starting FinFlow (the first run downloads and compiles everything; allow 10-20 minutes)"
docker compose --profile apps up -d --build

printf "Waiting for the web app"
for _ in $(seq 1 120); do
  if [ "$(docker inspect -f '{{.State.Health.Status}}' web-app 2>/dev/null)" = "healthy" ]; then
    echo
    echo
    echo "FinFlow is running:  http://localhost:8080"
    echo "Staff sign-in:       BOOTSTRAP_EMPLOYEE_EMAIL / BOOTSTRAP_EMPLOYEE_PASSWORD in .env"
    echo "Emails (Mailpit):    http://localhost:8025"
    echo "Stop:                docker compose --profile apps down"
    exit 0
  fi
  printf "."
  sleep 5
done
echo
echo "The web app did not become healthy in 10 minutes. Check: docker compose --profile apps ps"
exit 1
