#!/bin/bash
# Idempotently creates every platform topic and its dead-letter topic.
# Auto topic creation is disabled on the broker so typos fail loudly.
set -euo pipefail

BOOTSTRAP="${BOOTSTRAP:-kafka:29092}"
PARTITIONS="${PARTITIONS:-3}"
KT=/opt/kafka/bin/kafka-topics.sh

TOPICS=(
  identity.events
  banking.events
  banking.commands
  credit.events
  wallet.events
  commerce.events
  chat.messages
  stream.events
)

for topic in "${TOPICS[@]}"; do
  $KT --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
      --topic "$topic" --partitions "$PARTITIONS" --replication-factor 1 \
      --config retention.ms=604800000 --config min.insync.replicas=1
  $KT --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
      --topic "$topic.DLT" --partitions "$PARTITIONS" --replication-factor 1 \
      --config retention.ms=2592000000
done

echo "Topics:"
$KT --bootstrap-server "$BOOTSTRAP" --list
