#!/bin/bash
# Runs once on a fresh MySQL volume. One schema + one least-privilege user per service:
# a service can never read or write another service's tables (database-per-service).
set -euo pipefail

create_schema() {
  local schema="$1" user="$2" password="$3"
  if [ -z "$password" ]; then
    echo "missing password for $user" >&2
    exit 1
  fi
  mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS \`$schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$user'@'%' IDENTIFIED BY '$password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES, CREATE VIEW, LOCK TABLES
  ON \`$schema\`.* TO '$user'@'%';
SQL
  echo "schema $schema ready for $user"
}

create_schema identity      identity_svc      "${IDENTITY_DB_PASSWORD:-}"
create_schema wallet        wallet_svc        "${WALLET_DB_PASSWORD:-}"
create_schema commerce      commerce_svc      "${COMMERCE_DB_PASSWORD:-}"
create_schema notification  notification_svc  "${NOTIFICATION_DB_PASSWORD:-}"
create_schema account  account_svc  "${ACCOUNT_DB_PASSWORD:-}"
create_schema credit        lending_svc        "${LENDING_DB_PASSWORD:-}"
create_schema chat          chat_svc           "${CHAT_DB_PASSWORD:-}"
create_schema stream        stream_svc         "${STREAM_DB_PASSWORD:-}"

mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "FLUSH PRIVILEGES;"
