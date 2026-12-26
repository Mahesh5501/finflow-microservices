# FinFlow service catalog

Nine independent Maven applications use Java 21 and Spring Boot 3.5.6. Each has an individual Compose file and can also run on the host JVM; all Docker apps attach to the shared `finflow-net`. `finflow-common` is a shared library (`com.finflow:finflow-common:1.0.0`), not a service. Credit cards and loans belong to credit-service. The plain-language map is [architecture/SYSTEM_MAP.md](architecture/SYSTEM_MAP.md).

| Service / port | Ownership | Distinct technologies | Entry point under src/main/java |
|---|---|---|---|
| api-gateway / 18080 | Edge routing/authentication, rate limit, resilience, access/correlation logs | Cloud BOM 2025.0.3, Gateway WebFlux, OAuth2 resource server, reactive Redis, Resilience4j, Prometheus/Brave, Lombok (narrow) | com.finflow.apigateway.ApiGatewayApplication |
| identity-service / 18081 | Users, organisations/memberships, tokens, JWT/JWKS, identity-local audit | MVC, Security, JPA/MySQL, JJWT 0.12.6, blocking Redis, scheduled cleanup | com.finflow.identity.IdentityServiceApplication |
| wallet-service / 18082 | Personal wallet balances, transfers/history and wallet lifecycle | MVC, Security, JPA/MySQL, JJWT, optimistic locking; no Redis implementation | com.finflow.wallet.WalletServiceApplication |
| commerce-service / 18083 | Catalogue/categories, stock/cart, coupons/orders, fulfilment/returns and payment work | MVC, Security, JPA/MySQL, JJWT, PaymentPort HTTP/simulator adapters, optional Kafka, scheduled maintenance | com.finflow.commerce.CommerceServiceApplication |
| notification-service / 18084 | Customer inbox, delivery lifecycle (PENDING/SENT/FAILED/DEAD), mark-read, commerce-event dedupe | MVC, Security, JPA/MySQL, JJWT, optional Kafka consumer, scheduled retry; mail channel is a pluggable stub | com.finflow.notification.NotificationServiceApplication |
| banking-service / 18085 | Customer bank accounts, double-entry ledger, statements, transfers and holds | MVC, Security, JPA/MySQL, Flyway, Kafka outbox and inbox | com.finflow.banking.BankingServiceApplication |
| credit-service / 18086 | Credit cards, billing, disputes, loans and repayment | MVC, Security, JPA/MySQL, Flyway, Kafka outbox and inbox | com.finflow.credit.CreditServiceApplication |
| chat-service / 18087 | Direct conversations, history, read position, live delivery, presence | MVC, WebSocket, Security, JPA/MySQL, Flyway, optional Kafka, optional Lettuce presence | com.finflow.chat.ChatServiceApplication |
| streaming-service / 18088 | Video catalogue, publish, playback. File bytes in a directory or MinIO | MVC, Security, JPA/MySQL, Flyway, MinIO client when storage is minio | com.finflow.streaming.StreamingServiceApplication |

Business services also use Jakarta Validation, Actuator and H2 tests. Gateway has no database; business schemas belong exclusively to their service. Notification's old notificationservice package is a deprecated placeholder, not another application.

- [PROJECT_STATUS.md](../PROJECT_STATUS.md): overall/per-service progress, test evidence and risks.
- [ARCHITECTURE.md](ARCHITECTURE.md): end-to-end workflows, API inventory and configurations.
- [SERVICE_DEPENDENCIES.md](SERVICE_DEPENDENCIES.md): communication and contract impact.
- [DATABASE_DESIGN.md](DATABASE_DESIGN.md): schema ownership and mappings.

Root AGENTS.md covers current conventions; no service-specific copies were needed during setup. Update this catalog only when ownership, technology or entry points change.
