# Actual service dependencies

Runtime communication among the nine platform services. These are documented implementation facts, not freshly exercised integration guarantees. See [ARCHITECTURE.md](ARCHITECTURE.md) for sequences and [PROJECT_STATUS.md](../PROJECT_STATUS.md) for verification/risks.

| Caller/producer -> provider/consumer | Mechanism / contract | State and impact when changing |
|---|---|---|
| Gateway -> identity | HTTP auth/org/user-me routes; public JWKS | Configured; identity contract changes may affect edge routes/security and clients |
| Gateway -> wallet | HTTP `/customer/wallet/**`, `/wallets/**`, `/users/{userId}/wallet` | Configured; preserve route distinctions from identity `/users/me` |
| Gateway -> banking-service | HTTP accounts, transactions and statements | Wallet lookup routes have priority over Identity's broad user route |
| Gateway -> credit-service | HTTP cards, card applications, limit requests, payment lookups and loans | Lending owns the platform card routes |
| wallet-service and credit-service -> banking-service | Kafka banking.commands / banking.events | Wallet transfers, loan and card bank effects complete asynchronously |
| Gateway -> commerce | HTTP products/categories/carts/coupons/orders/returns | Configured; check edge routing when path families change |
| Gateway -> notification | HTTP notifications paths | Configured; inbox requires bearer token |
| Gateway, wallet, commerce, notification, account, lending -> identity | HTTP GET /.well-known/jwks.json; RS256 JWT sub/email/permissions, orgIds where consumed | Gateway resource server; other services custom cached JWKS. Signing key/kid persist via a configured identity key file; replicas must share the same provisioned key. |
| Commerce -> wallet | RestClient, caller JWT; GET /api/v1/users/{userId}/wallet, POST /api/v1/wallets/{walletId}/withdrawals or /deposits; amount and Idempotency-Key | Main payment.provider=wallet; tests simulated or mock HTTP. Charge key commerce-pay-{orderId}, refund commerce-refund-{orderId}; owner checks constrain staff refunds |
| Commerce -> domain_event_outbox -> transport (log/Kafka) -> notification | JSON commerce.events, orderId partition key, duplicated CommerceDomainEvent | Outbox write is transactional; relay drains PENDING. Kafka flags default false locally; Compose apps enables Kafka. Consumer dedupes on dedupe_key |
| Wallet -> log/Kafka wallet.events -> notification | JSON WalletDomainEvent TRANSFER_COMPLETED | Logging by default; Kafka optional. Publishes afterCommit. Notification creates two inbox rows (sender + recipient) |

Commerce events: ORDER_PAID, ORDER_CANCELLED, ORDER_EXPIRED, ORDER_FULFILLED, RETURN_COMPLETED. Payload fields: type, orderId, orderNumber, organisationId, customerUserId, totalAmount, currencyCode, occurredAt. No recipient email or unique event ID. When changing this contract, inspect both event models/configs plus publisher and consumer tests; logging publication does not deliver to notification.

## Infrastructure and ownership

- Identity/wallet/commerce/notification own their separate MySQL schemas; shared local MySQL instance is not a shared data-access API. No cross-service DB joins/transactions.
- Gateway uses shared Redis token buckets; identity uses Redis fixed-window auth limits. Wallet has no Redis implementation.
- Commerce and notification have custom conditional Kafka configs despite default Kafka auto-configuration exclusion. No wallet/identity event pipeline is implemented.
- Mail calls in identity and notification are log-only, not SMTP/provider dependencies. Fulfilment is state management without a shipping integration.
- Static localhost service URLs are defaults. Compose supplies seven platform applications and uses Kafka at kafka:29092. Host JVMs use localhost:9092. The topic initializer provisions platform topics. Notification subscribes to platform topics through EnvelopeEventListener.

## Contract-change handoff

Record changed services, endpoint/event/claim fields, compatibility and caller/consumer verification in the progress checkpoint. Update this file only when actual communication or dependencies change. Inspect directly affected callers/providers and expand only when an observed dependency requires it; do not infer that all services need rebuilding.
