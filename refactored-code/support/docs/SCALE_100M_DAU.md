# Scale posture for 100 million daily active users

This document explains how the commerce and banking paths in `refactored-code` are shaped for a large user base. A laptop running Docker Compose does not serve 100 million daily active users. The numbers below are a capacity model, not a load-test result.

## What 100 million DAU means in requests

Assume 100 million people open the app on a day, and about 10 percent of them move money (checkout, transfer, or deposit). That is 10 million money writes per day.

Spread across 16 waking hours that is about 175 writes per second on average. A peak of 10 times the average is about 1,750 money writes per second. Catalogue reads are much higher: if each active user browses 20 pages, that is 2 billion reads per day, or roughly 35,000 reads per second average and several hundred thousand at peak. Reads must hit cache. Writes must stay on one aggregate at a time.

## What each store is for

| Store | Owns | Why it scales |
|---|---|---|
| MySQL, one schema per service | Orders, wallets, bank accounts, journals | A write locks one order, one wallet, or one vault shard. It does not lock the whole database. |
| Redis | Gateway rate limits and the commerce category cache | Hot reads leave MySQL. Cache keys include the organisation so a cache hit cannot skip an auth check that was never stored. |
| Kafka | `commerce.events`, `banking.events`, wallet events | The HTTP request commits the database row and an outbox row. A relay publishes after commit. Consumers dedupe. |

Chat (Cassandra) and video bytes (object storage) are not in this phase. They need their own services and databases later.

## Rules that are in the code

- Application processes keep no money state. Restarting a pod does not lose a balance.
- A commerce charge uses `POST /api/v1/wallets/{walletId}/payments` with `Idempotency-Key: commerce-pay-{orderId}`. The wallet also refuses a second capture for the same order id.
- A refund uses `POST /api/v1/payments/orders/{orderId}/refunds` with `commerce-refund-{orderId}`. The sum of refunds cannot exceed the capture.
- The wallet HTTP call is outside the order transaction. If the call times out, the order stays `ACTION_REQUIRED` and stock stays reserved.
- `PaymentRecoveryJob` asks the wallet internal API whether that order was captured. If it was, the order becomes `CONFIRMED`. If the reservation already expired, the job refunds the capture.
- Reservation expiry and abandoned-cart cleanup run on a schedule. ShedLock (`shedlock` table) lets only one commerce instance run that tick.
- Domain events leave through `domain_event_outbox`, not a second write to Kafka inside the request.
- Bank cash no longer posts every deposit and withdrawal to one `CASH_VAULT` row. `GlAccounts.cashVaultId` picks `CASH_VAULT_00` through `CASH_VAULT_15` from the idempotency key or transfer id. The same key always picks the same shard, so a retry locks the same row. Cash on reports is the sum of the original account and the sixteen shards.

## What you would add before a real 100 million DAU launch

- More MySQL primaries, one per service, with read replicas for statements and order history.
- Kafka partitions keyed by `orderId` or `accountId`, and consumer groups that grow with the partition count.
- A Redis cluster for rate limits, still with a short TTL.
- Horizontal pods behind the gateway. No sticky sessions.
- A separate region only after the single-region path is measured. Active-active money writes need a clear owner per account, not two databases accepting the same debit.

## What this document does not claim

No load test at 1,750 writes per second was run here. Simulated deposits are not NEFT. The recovery job is correct for the uncertain-charge and late-capture cases described above. It is not a substitute for measuring p99 latency on production hardware.
