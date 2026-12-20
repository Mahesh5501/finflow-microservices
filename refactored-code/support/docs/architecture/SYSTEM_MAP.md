# FinFlow system map

One person, one login, four products, nine running services. This is the current shape of `refactored-code` as of 2026-12-20. The older high-level design still describes the bank and the shop in more detail. When they disagree about chat, video, or the service count, this page wins.

## The picture

A customer, a merchant, a bank employee, and an admin all call the gateway on port 18080. The gateway checks the token and forwards the path. Identity issues that token. No product has its own login.

| Product | What the person does | Services | Where the data lives |
|---|---|---|---|
| Bank | Open an account, deposit, transfer, pay a saved payee, read a statement, apply for a card or a loan | banking-service 18085, credit-service 18086 | `banking` and `credit` schemas |
| Shop | Browse, cart, pay, track a shipment, return | commerce-service 18083, wallet-service 18082 | `commerce` and `wallet` schemas |
| Chat | Direct conversation, live delivery, read position | chat-service 18087 | `chat` schema, Redis presence. A new message is also an inbox event on `chat.messages` |
| Watch | Upload a draft, publish, search, play | streaming-service 18088 | `stream` schema, file bytes in MinIO or a local directory. The first publish is an inbox event on `stream.events` |

Notification-service on 18084 is the inbox. It is not a fifth product. Shop and wallet events can become inbox rows. Chat does not wait for that inbox. The socket delivers the message.

## How money connects

There are two balances for one person.

- The **wallet** is the shop purse. Checkout charges it with the key `commerce-pay-{orderId}`. A refund uses `commerce-refund-{orderId}`.
- The **bank ledger** is the savings book. Deposits, withdrawals, transfers, and saved-payee payments post there. Card charges and loan movements ask the same ledger to move money, over Kafka topic `banking.commands`. The wallet can also send a command on that topic.

A shop payment does not spend the savings account. A bank deposit does not top up the wallet by itself.

Rails, the card network, and the credit bureau stay simulated.

## What is shared

| Piece | Used by |
|---|---|
| Gateway 18080 | Every call, including the chat socket |
| Identity 18081 | Login, organisations, the public signing key |
| MySQL 3307 | One server, one schema per service. No service reads another service's tables |
| Redis 6379 | Gateway limits, identity login limits, chat presence |
| Kafka | Shop and wallet events, bank commands, chat messages |
| MinIO 9000 | Video bytes only |

`finflow-common` is a library for correlation ids and money scale. It is not a running service. Chat and streaming do not depend on it.

## What was not merged

Each running service stays. A merge would put unrelated work in one process: a video upload restart would take payments with it, and the shop balance would sit in the same transaction as the bank ledger.

The only unused piece is the Kafka topic `stream.events`. Compose creates it. The streaming service does not publish to it.

## Start the whole system

From `refactored-code`:

```bash
./scripts/run-all.sh
```

If MySQL was created before the chat and stream schemas existed, recreate the volume once with `docker compose down -v`, then start again.
