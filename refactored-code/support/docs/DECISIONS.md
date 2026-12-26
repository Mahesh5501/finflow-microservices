# Evident decisions and unresolved questions

Assessment date: 2026-11-07. These are observations of code/configuration, **not newly approved architecture decisions**. Where intent cannot be established, it is explicitly unknown. Broader target-design proposals remain in 02-hld, 03-lld and SystemDesign.

## 2026-12-26 — separate local Compose files by app

Approved: shared infrastructure lives in `infrastructure/docker-compose.yml`; each app has its own self-contained Compose file and joins the external `finflow-net`. Small common container settings are repeated in app files to avoid an extra `extends` file. The root `start.sh` and `start.cmd` launchers start infrastructure before requested apps rather than relying on cross-app `depends_on`. Named data volumes retain their existing Docker names. This allows running one app independently or connecting separately launched apps on the shared network without changing their APIs or runtime contracts.

## 2026-12-26 — make observability opt-in

Approved: Prometheus and Grafana use the `observability` Compose profile rather than starting with every app by default. This lowers the default local stack's resource use while retaining monitoring on demand. Start them from the repository root, after `.env` exists, with `docker compose --env-file .env -p finflow --profile observability -f infrastructure/docker-compose.yml up -d prometheus grafana`. Prometheus scrape/alert configuration and Grafana provisioning/dashboard files remain required when the profile is used.

## 2026-12-20 — keep nine services

The platform is one login and four products (bank, shop, chat, watch). No running service was merged or removed.

| Decision | Evidence | Reason |
|---|---|---|
| Keep wallet separate from the bank ledger | Commerce charges the wallet by order id. Banking posts deposits and transfers on its own ledger | One person has two balances. Mixing them would let a shop checkout lock the savings book |
| Keep credit separate from banking | Credit sends `banking.commands`. Banking owns the ledger | Card billing and loan repayment are a product on top of the ledger, not another copy of it |
| Keep chat and streaming separate from each other and from commerce | Chat owns a socket and the `chat` schema. Streaming owns catalogue rows and object bytes | A video upload and a conversation do not belong in the order transaction |
| Leave `stream.events` unused | Compose creates the topic. Streaming does not publish it | The topic is spare. The service is not |

## Decisions evident in the implementation

| Decision | Evidence | Established reason / consequence |
|---|---|---|
| Seven platform services plus `finflow-common` | Platform POMs depend on `com.finflow:finflow-common:1.0.0`; the four card prototypes were removed after lending absorbed them | Services stay independently deployable. The library holds correlation-id and money-scale rules only. |
| Gateway WebFlux; business services MVC/JPA | Gateway Cloud WebFlux dependencies; servlet controllers/security in other modules | Reactive edge and blocking persistence are separate. No evidence that all services should become reactive. |
| Database per owning service on one local MySQL instance | Four JDBC schema URLs and separate repository/entity packages | Ownership isolation at application level; local deployment shares root credentials and infrastructure. No cross-schema transactional guarantee. |
| User-owned single wallet | wallet.user_id unique; owner checks in WalletService | Actual model is one wallet per user, irrespective of organisation/currency. Org-scoped wallets in target notes are not implemented. |
| Materialized balance + movement history | Wallet.balance, WalletHistory, WalletTransfer | Source comments explicitly cite constant-time balance reads, statements and atomic transfers. This is not a complete double-entry ledger. |
| Domain methods and optimistic locking for wallets/stock | Wallet.credit/debit; Product.reserveStock; @Version; HTTP conflict advice | Source explicitly describes moderate contention and retryable conflicts. Orders/returns/payment work do not have the same protection. |
| Stateless access JWT, opaque persisted session/action tokens | SecurityConfig, JwtService, TokenCrypto, token entities | Code/comments establish asymmetric private-key ownership and hash-only database token storage. Access token defaults 15 min; refresh 7 days; no immediate access-token revocation. |
| Membership roles map to permission strings | OrgRole and AuthService.loadOrgAccess | APIs check permissions rather than role labels. A flat union across memberships is current behaviour; cross-org permission policy is unresolved. |
| Redis shared as infrastructure with owner keyspaces | Root README, identity limiter, gateway limiter | README explicitly rejects a separate Redis service/shared starter until justified by duplicated MVC patterns. Wallet currently has no Redis dependency/use. |
| Payment port with conditional adapters | PaymentPort, WalletPaymentAdapter, SimulatedPaymentAdapter | Allows real wallet HTTP versus in-process outcomes. Main configuration uses wallet; tests simulated. Some comments describing a simulated local default are stale. |
| Place locally, then call wallet outside placement transaction | OrderPlacementService; CommerceService; PaymentSettlementService; TransactionTemplate | Source comments explicitly avoid wallet HTTP inside order DB transaction. PaymentOutbox records intent; an automatic drain/recovery worker is absent. |
| Immutable order item price/name snapshots | OrderItem; OrderPlacementService | Existing orders preserve placement values when catalogue changes; separate embedded shipping address belongs to order. |
| Separate payment outcomes | PaymentOutcome and OrderStatus | Explicit source rationale keeps decline and uncertain/manual-action outcomes distinct; uncertain calls retain stock. Expiry semantics still need reconciliation. |
| Optional Kafka, log publisher fallback | Conditional event configs/listener; main properties | Supports local execution with Kafka disabled. Logging publisher does not invoke notification in process. No durable event-delivery guarantee. |
| Consumer dedupe by event type + order | NotificationRecord unique constraint and dispatcher | Source explicitly aims to suppress Kafka redelivery. Sequential duplicate suppression tested, concurrency and real delivery not proven. |
| Persist notification before channel delivery | NotificationDispatcher + TransactionTemplate | Inbox row commits as PENDING first; channel failure updates FAILED/DEAD without losing the record. Fintech at-least-once inbox; not exactly-once email. |
| Commerce transactional domain-event outbox | domain_event_outbox + OutboxCommerceEventPublisher + DomainEventOutboxRelay | Business TX writes outbox; relay sends to log/Kafka after commit. Distinct from payment_outbox. Consumers remain idempotent. |
| Kafka dual listeners in Compose | docker-compose kafka env | Host apps use localhost:9092; containers use kafka:29092. Fixes prior localhost-only advertised listener. |
| Identity SMTP via optional local file; notification mail still stub | identity MailService + spring-mail; application-local.properties | Identity sends SMTP when `mail.enabled=true` (local file or deploy config); default off with API token exposure. Notification delivery remains a log/email stub with force-fail for tests. |
| Hibernate-managed schema and H2 tests | Main ddl-auto=update; test create-drop | Existing implementation choice. Original reason and production suitability not established; no migration tool/baseline. |
| Non-root Java 21 containers, skip tests at image build | All Dockerfiles | Runtime UID/GID 10001; Maven build stage skips tests. Reason for skip policy is not documented. |
| Local Maven Central mirror | Gateway/identity/wallet .mvn/maven.config and settings; commerce settings without selector | Identity settings comment explicitly avoids company Nexus 401 for public dependencies. Notification has no corresponding settings; Docker build excludes these files. |
| Keep legacy types only while they have callers | Commerce PaymentSimulator removed 2026-11-11 after caller review; notification legacy type unchanged | Historical learning examples do not require keeping a no-op Commerce class indefinitely. |

## Decisions requiring discussion

1. **Replay contract:** global versus scoped key namespace, retention, payload fingerprint and collision response; how internal commerce payment keys are protected from user-submitted wallet keys.
2. **Authorization model:** should members manage catalogue/fulfilment/return approvals? What permission belongs to each organisation? Are wallets personal or organisation-owned? Is self-service deposit/block/unblock intended only for the demo?
3. **Refund authority:** staff workflow cannot rely on staff JWT ownership of customer wallets. Define a constrained internal refund contract/service identity and refund audit before adding credentials.
4. **Payment consistency:** how to reconcile uncertain wallet outcomes before expiry/cancel; durable charge/refund intent, retries, worker authentication, state transitions and recovery ownership. Do not persist raw end-user access tokens as an incidental worker workaround.
5. **Returns:** full versus partial returns, eligibility/window, one or multiple returns, stock/refund idempotency and resulting order status.
6. **Money:** commerce scale 4 versus wallet scale 2, permitted currencies, order caps, discount rounding and deterministic charge/refund amounts.
7. **Keys and sessions:** file-backed RSA persistence is implemented (see dated decision below); managed storage/overlapping rotation, issuer/audience, multi-replica operational provisioning, refresh replay/reuse detection, invitation supersession and access revocation expectations remain unresolved.
8. **Delivery guarantees:** required event durability, unique event IDs/schema evolution, publication ordering, notification retry/DLT, real provider and recipient lookup. Current payload has customerUserId, not an email address.
9. **Schema lifecycle:** initial migration baseline for existing personal databases, local/test/production profiles, dedicated DB users and explicit FK/index choices.
10. **Runtime scope:** learning project versus deployable product; full Compose stack/listeners, secrets/TLS, trusted proxies, public metrics/CORS and CI acceptance checks.
11. **Build reproducibility:** why wrapper distribution is 3.10.0 in four services while installed Maven 3.9.16 was used, and how to address OneDrive/plugin packaging failures without changing business code.

No outcomes for these questions were inferred or implemented during this documentation assessment.

## 2026-11-07: Persist identity signing keys across restarts

Approved task: stop identity restarts invalidating issued JWTs. Use one binary PKCS#8 RSA private-key file, derive its matching public key and deterministic kid, and preserve existing RS256 claims/JWKS. This avoids another metadata/public-key file getting out of sync and uses existing Java/JJWT dependencies. SigningKeyStore handles loading/local bootstrap; JwtService keeps token/JWKS responsibilities.

Local mode may bootstrap once, with a lock and atomic publication. Invalid existing files fail rather than implicitly rotating. The originally added prod properties file was removed at the user's request (see update below); provisioned secret mounts now require explicit key-path and generation-disabled settings. Key bytes are ignored by Git; filesystem ACLs, durable storage and secure provisioning remain deployment responsibilities. Relative local paths depend on working directory; deployment should use an absolute path. Previous in-memory keys cannot be migrated, so the first upgrade requires reauthentication.

Scope deliberately excludes automated rotation/KMS integration and issuer/audience changes. One-key JWKS replacement cannot guarantee overlap for existing tokens; plan staged multi-key publication/retirement before implementing rotation. Existing consumers need no code changes for stable key/kid reuse; live multi-service restart and multi-replica guarantees remain unverified. Tests exercise independent-JVM persistence and production configuration, not a full deployment.

## 2026-11-07: Use one identity runtime properties file

At the user's request, removed identity-service/src/main/resources/application-prod.properties to simplify configuration. application.properties retains persistent-key loading/local bootstrap and environment overrides. Deployment requiring a pre-provisioned key must explicitly set IDENTITY_SIGNING_KEY_PATH and IDENTITY_GENERATE_KEY_IF_MISSING=false; activating prod alone no longer supplies those safeguards. Required-key configuration tests retain missing-key rejection and provisioned-key loading coverage without depending on a prod resource. No JWT algorithms, claims, routes, database schema or organisation behavior changed.

## 2026-11-07: Lombok only in api-gateway where accessors/constructors/loggers are pure boilerplate

At the user's request, added optional Lombok to api-gateway and applied it only where it removed clear boilerplate: `@Getter`/`@Setter` on `GatewayProperties` (and nested bindable types), `@RequiredArgsConstructor` on `SecurityConfig`/`GlobalErrorConfig`, and `@Slf4j` on logging classes. Filters/config beans without fields were left explicit. `@Data` is avoided. Other FinFlow services remain Lombok-free; DTOs continue to prefer records.

## 2026-11-08: Identity SMTP simplified to one local file

Identity sends plain-text mail via JavaMailSender when `mail.enabled=true`. Local setup is only gitignored `application-local.properties` (from `*.example`), auto-imported on normal start. Removed `mail` profile, `mail-secrets.env`, and `run-with-mail.ps1`. Default remains off (Postman tokens). Tests keep `mail.enabled=false`. Notification mail unchanged.

## 2026-11-08: Identity narrow Lombok (user-approved)

Identity uses Lombok only for `@Getter` (entities/`ApiException`) and `@Slf4j`. Explicit constructors kept for DI visibility â€” no `@RequiredArgsConstructor`. No `@Data`. DTOs remain records.

## 2026-11-08: Identity rate-limit Redis down â†’ 503

Login/forgot/resend still fail closed when Redis is unreachable (no unlimited attempts). Response is `503 RATE_LIMIT_UNAVAILABLE`, not the security entry-point `401 Valid Bearer access token required`.

## 2026-11-09: Initialize the commerce ShedLock table before scheduled jobs

The user approved automatic table creation after a runtime log showed that Hibernate had not created commerce.shedlock. Keep initialization small and local to ProductionFeaturesConfig.lockProvider: use the existing JdbcTemplate to execute CREATE TABLE IF NOT EXISTS before returning the LockProvider. This avoids a separate SQL file, runner, entity/repository or migration dependency for this task and preserves existing lock rows. The database account requires CREATE permission; failure prevents provider initialization. This does not repair incompatible existing schemas, replace production migration management, or prove successful deployment. No SQL/startup/tests were executed by the agent; the latest user run is blocked by an invalid compiled WalletPaymentAdapter.

## 2026-11-11: Commerce feature-first modular monolith

Complete the existing Catalogue migration and organise cart/order/returns/coupon by api audience, application, domain, persistence and DTO. Keep the application root, stack, schema and HTTP/event contracts. Retain a cohesive CatalogueService; introduce CouponService to remove coupon management from the order facade. Move the order-to-event factory to order.application so event infrastructure does not depend back on entities. Rename the existing payment seam/adapters to PaymentGateway, WalletPaymentGateway and MockPaymentGateway while retaining wallet/simulated configuration and one provider path. No new dependency, CQRS or microservice.

Activate the existing cache annotations, guard membership before category cache lookup, and make the category DTO compatible with the configured serializer. Keep wallet HTTP outside the placement transaction and document actual recovery/concurrency gaps rather than promising durable outbox processing. A regression exposed repeated UNCERTAIN -> ACTION_REQUIRED self-transition failure; settlement now retains that state while updating pending work, preserving the domain transition rules. See commerce architecture and change inventory for verified checks and remaining production-readiness work.

## 2026-11-11: Explicit standalone Commerce testing mode and cleanup

Use a local profile alone plus loopback binding to permit commerce.security.jwt-validation-enabled=false. Supply one server-configured principal instead of permitAll/null controllers or trusting unsigned token claims/request owner headers. Keep normal JWT verification enabled by default, preserve permissions/org/owner checks, and reject unsafe bypass startup. Register the JWT filter only in Spring Security's chain. Local simulation avoids dependencies on Identity/Wallet; health skips those disabled integrations. Restore normal behavior by removing local, or explicitly turn validation back on.

PaymentResult adds internal simulation metadata; simulated approvals need no fabricated wallet/ledger references, while real approvals retain CommerceOrder reference validation. Fix automatic single-seller cart inference with a short transaction rather than enabling open-in-view or wrapping external payment in a transaction. Remove completed migration scripts/backups/scaffold markers and unused PaymentSimulator under the user's cleanup request, preserving active sources/tests and learning docs. No dependency/schema/public API changes.
