# identity-service

FinFlow's identity provider and customer master. It owns **who a user is** (credentials, email verification,
platform roles, organisation memberships), **what they may do** (permissions embedded in RS256 access tokens),
and **the customer record** (profile, lifecycle status, KYC). Every other FinFlow service trusts identity through
the public JWKS and reacts to customer changes through the `identity.events` Kafka topic.

| | |
|---|---|
| Port | `18081` |
| Base package | `com.finflow.identity` |
| Database / schema | MySQL `identity` (Flyway-managed, Hibernate `ddl-auto=validate`) |
| Stack | Java 21, Spring Boot 3.5.6, Spring Security (stateless JWT), JPA, Flyway, Redis (rate limits), Kafka (transactional outbox), springdoc 2.8.13, Micrometer/Prometheus + Brave tracing |
| Current platform docs | [architecture](../support/docs/ARCHITECTURE.md), [permissions](../support/docs/PERMISSIONS.md), and [service dependencies](../support/docs/SERVICE_DEPENDENCIES.md) |

---

## 1. Responsibilities

- **Accounts** — register, verify email, login, refresh, logout, forgot/reset/change password.
- **Tokens** — 15-minute RS256 access JWTs; opaque, hashed, single-use, rotating refresh tokens grouped into
  families with reuse detection; JWKS at `/.well-known/jwks.json`.
- **RBAC** — platform roles `CUSTOMER`, `BANK_EMPLOYEE`, `ADMIN` (table `user_roles`); role → permission mapping is
  configuration, not code. Organisation roles add permissions plus `commerce:merchant`.
- **Customers** — profile (full name, DOB, phone, address, tax id stored as HMAC hash + last 4), lifecycle status
  `PENDING_KYC → ACTIVE → SUSPENDED / BLOCKED / CLOSED` with reason + audit.
- **KYC** — submission (PAN / AADHAAR / PASSPORT / DRIVING_LICENCE; number stored as hash + last 4), document upload
  with type/size/magic-byte validation and SHA-256, employee review queue, approve/reject.
- **Events** — transactional outbox → Kafka `identity.events`.
- **Audit** — security-relevant actions (logins, failures, token reuse, role changes, status changes, KYC decisions,
  document views) recorded without PII.

## 2. Architecture

### 2.1 High-level design (component view)

```mermaid
flowchart LR
    client([Web / mobile / Postman]) --> gw[api-gateway]
    gw -->|Bearer JWT| id

    subgraph id[identity-service :18081]
        direction TB
        f[Filters: CorrelationId → RateLimit → JwtAuth]
        subgraph api[API]
            ac[AuthController]
            cc[CustomerController]
            kc[KycController]
            krc[KycReviewController]
            adm[AdminController]
            oc[OrgController]
            jw[JwksController]
        end
        subgraph app[Application]
            as[AuthService]
            cs[CustomerService]
            ks[KycService]
            rs[RoleService]
            os[OrgService]
            aud[AuditService]
            pr[PermissionResolver]
            jwt[JwtService]
            ds[DocumentStorage]
            ob[OutboxPublisher]
        end
        relay[OutboxRelay @Scheduled]
        f --> api --> app
    end

    app --> mysql[(MySQL identity)]
    ds --> fs[(DOCUMENT_STORAGE_DIR)]
    f --> redis[(Redis rate limits)]
    relay -->|poll FOR UPDATE SKIP LOCKED| mysql
    relay -->|acks=all, idempotent| kafka[[Kafka identity.events]]
    kafka --> consumers[accounts / cards / loans / wallet / notification ...]
    gw -. JWKS .-> jw
    consumers -. JWKS .-> jw
```

### 2.2 Low-level design (packages)

```text
com.finflow.identity
├── auth/            api (AuthController, JwksController) · application (AuthService, TokenCleanupJob)
│                    domain (User, RefreshToken, tokens) · persistence · dto
├── customer/        api (CustomerController, KycController, KycReviewController)
│                    application (CustomerService, KycService, DocumentStorage)
│                    domain (CustomerProfile, CustomerStatus, KycSubmission, KycDocument, enums) · persistence · dto
├── rbac/            api (AdminController) · application (RoleService, StaffBootstrap) · domain (PlatformRole, UserRole)
├── organization/    api · application (OrgService) · domain (Organisation, Membership, OrgRole, invites)
│   └── audit/       AuditLog, AuditService (cursor paging)
├── outbox/          OutboxEvent, OutboxPublisher (Propagation.MANDATORY), OutboxRelay, IdentityEventTypes
├── security/        SecurityConfig, JwtService, JwtAuthFilter, AuthenticatedUser, AccessTokenClaims,
│                    AuthorizationProperties, PermissionResolver, SensitiveDataHasher, TokenCrypto, ratelimit/
├── common/          Masking · pagination (CursorCodec, CursorPage) · web (CorrelationIdFilter, OpenApiConfig)
└── exception/       ApiException, GlobalExceptionHandler (RFC 7807), ProblemDetails
```

### 2.3 Data model (ER)

```mermaid
erDiagram
    app_user ||--o{ user_roles : has
    app_user ||--o{ refresh_token : owns
    app_user ||--o{ password_reset_token : owns
    app_user ||--o{ email_verification_token : owns
    app_user ||--|| customer_profile : "is"
    app_user ||--o{ kyc_submission : submits
    kyc_submission ||--o{ kyc_document : contains
    organisation ||--o{ membership : has
    app_user ||--o{ membership : joins
    organisation ||--o{ org_invite_token : issues

    app_user {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar status
        bit email_verified
        datetime last_login_at
        bigint version
    }
    user_roles {
        bigint id PK
        bigint user_id FK
        varchar role "CUSTOMER|BANK_EMPLOYEE|ADMIN"
    }
    refresh_token {
        bigint id PK
        bigint user_id FK
        char token_hash UK "SHA-256"
        varchar family_id
        datetime expires_at
        datetime used_at
        bit revoked
    }
    customer_profile {
        bigint user_id PK
        varchar full_name
        date date_of_birth
        varchar phone
        varchar tax_id_hash "HMAC"
        char tax_id_last4
        varchar status
        varchar kyc_status
        varchar status_reason
    }
    kyc_submission {
        bigint id PK
        bigint user_id FK
        varchar document_type
        varchar document_number_hash "HMAC"
        char document_number_last4
        varchar status "SUBMITTED|APPROVED|REJECTED"
        bigint reviewed_by
    }
    kyc_document {
        bigint id PK
        bigint submission_id FK
        varchar content_type
        bigint size_bytes
        char sha256
        varchar storage_key
    }
    outbox_events {
        bigint id PK
        varchar event_id UK
        varchar event_type
        varchar aggregate_id
        text payload
        varchar status "PENDING|PUBLISHED|FAILED"
        int attempts
        datetime next_attempt_at
    }
    audit_log {
        bigint id PK
        bigint actor_user_id
        varchar action
        varchar result
        varchar correlation_id
    }
```

`organisation`, `membership` and `org_invite_token` keep their existing shape. The authoritative DDL is
`src/main/resources/db/migration/V1__baseline.sql`.

## 3. Key flows

### 3.1 Login

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant RL as RateLimitFilter (Redis)
    participant A as AuthService
    participant DB as MySQL
    participant J as JwtService

    C->>RL: POST /api/v1/auth/login {email, password}
    RL->>A: within quota
    A->>DB: load user, BCrypt verify
    alt bad credentials / unverified / BLOCKED or CLOSED
        A->>DB: audit LOGIN_FAILURE (reason code only, committed)
        A-->>C: 401 / 403 application/problem+json
    end
    A->>DB: roles (user_roles), memberships, customer status
    A->>A: PermissionResolver: role perms ∪ org-role perms (+ commerce:merchant)
    A->>J: sign RS256 {sub,email,roles,permissions,orgIds,customerStatus,iss,jti,exp=15m}
    A->>DB: insert refresh_token(hash, new family_id), audit LOGIN_SUCCESS, last_login_at
    A-->>C: 200 {accessToken, refreshToken, expiresInSeconds: 900, roles, customerStatus}
```

### 3.2 Refresh rotation and reuse detection

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant A as AuthService
    participant DB as MySQL

    C->>A: POST /api/v1/auth/refresh {refreshToken: R1}
    A->>DB: UPDATE refresh_token SET used_at=now WHERE hash=H(R1) AND unused AND not revoked AND not expired
    alt 1 row updated (R1 was valid)
        A->>DB: insert R2 in same family
        A-->>C: 200 {accessToken, refreshToken: R2}
    else R1 exists but was already used / revoked
        A->>DB: revoke every token in R1's family
        A->>DB: audit REFRESH_TOKEN_REUSE_DETECTED (committed despite the error)
        A-->>C: 401 REFRESH_TOKEN_REUSED
        Note over C,DB: R2 held by the legitimate client is now dead too → re-login required
    else unknown / expired
        A-->>C: 401 INVALID_TOKEN
    end
```

Logout revokes the whole family of the presented token. Password reset/change and BLOCKED/CLOSED status changes
revoke all of the user's refresh tokens. Access tokens are not revocable and expire within 15 minutes.

### 3.3 KYC

```mermaid
sequenceDiagram
    autonumber
    participant Cu as Customer
    participant K as KycService
    participant S as DocumentStorage
    participant E as Bank employee (kyc:review)
    participant CS as CustomerService
    participant O as outbox_events

    Cu->>K: POST /customers/me/kyc {documentType, documentNumber}
    K->>K: validate format, HMAC hash + last4 (number never stored/logged)
    K->>O: identity.kyc.submitted
    Cu->>K: POST /customers/me/kyc/{id}/documents (multipart file)
    K->>S: size ≤ 5 MB, PDF/JPEG/PNG, magic bytes match, SHA-256, atomic write
    E->>K: GET /kyc/reviews?limit=&cursor= (oldest pending queue)
    E->>K: GET /kyc/reviews/{id}/documents/{docId}/content (audited view)
    alt approve (≥1 document, reviewer ≠ customer)
        E->>K: POST /kyc/reviews/{id}/approve
        K->>O: identity.kyc.approved
        K->>CS: PENDING_KYC → ACTIVE
        CS->>O: identity.customer.status-changed
    else reject
        E->>K: POST /kyc/reviews/{id}/reject {reason}
        K->>O: identity.kyc.rejected (customer may resubmit)
    end
```

### 3.4 Customer status lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING_KYC: register
    PENDING_KYC --> ACTIVE: KYC approved
    ACTIVE --> SUSPENDED
    SUSPENDED --> ACTIVE
    PENDING_KYC --> BLOCKED
    ACTIVE --> BLOCKED
    SUSPENDED --> BLOCKED
    BLOCKED --> ACTIVE
    PENDING_KYC --> CLOSED
    ACTIVE --> CLOSED
    SUSPENDED --> CLOSED
    BLOCKED --> CLOSED
    CLOSED --> [*]
```

`ACTIVE` always requires approved KYC. `BLOCKED` and `CLOSED` revoke all sessions and deny login/refresh.
`CLOSED` requires `customers:manage`; staff cannot change their own status. Every change needs a reason, is audited
and emits `identity.customer.status-changed`.

## 4. Security

### 4.1 Roles and permissions

Configured via `identity.authorization.role.<ROLE>` / `identity.authorization.org-role.<ROLE>` (blueprint §3).

| Role | Permissions |
|---|---|
| `CUSTOMER` (every registration) | `profile:read/write`, `accounts:read/write`, `cards:read/write`, `loans:read/write`, `wallet:read/write`, `commerce:read/write`, `notifications:read/write` |
| `BANK_EMPLOYEE` | all customer `:read` permissions + `kyc:review`, `customers:read`, `accounts:manage`, `cards:manage`, `loans:manage`, `wallet:manage` |
| `ADMIN` | everything above + `admin:all`, `audit:read`, `customers:manage` |
| Org `ORG_ADMIN` | `org:manage`, `members:manage`, wallet/commerce/notifications/cards read+write, **`commerce:merchant`** |
| Org `FINANCE_OPERATOR`, `MEMBER` | wallet/commerce/notifications/cards read+write, **`commerce:merchant`** |

A user's permissions are the sorted union of their platform roles and active org memberships. Staff accounts are
created only via environment bootstrap (`BOOTSTRAP_ADMIN_*`, `BOOTSTRAP_EMPLOYEE_*`, password ≥ 12 chars, nothing
hard-coded) or promoted by an admin through `/api/v1/admin/users/{userId}/roles`. The last `ADMIN` cannot be revoked.

### 4.2 Access token (JWT, RS256)

```json
{
  "iss": "finflow-identity",
  "sub": "42",
  "jti": "7b0e5c8e-5d5f-4b0f-9a3c-0f7c3e3f1e2a",
  "iat": 1797580800,
  "exp": 1797581700,
  "email": "asha@example.com",
  "roles": ["CUSTOMER"],
  "permissions": ["accounts:read", "accounts:write", "commerce:merchant", "..."],
  "orgIds": [7],
  "customerStatus": "ACTIVE"
}
```

Header carries `kid` (base64url SHA-256 of the public key). `customerStatus` is omitted for users without a customer
profile. Verifiers must check signature via JWKS, `iss=finflow-identity` and `exp`.

### 4.3 Other controls

- Stateless, CSRF off, **CORS disabled** (the gateway owns CORS). `@EnableMethodSecurity` with `hasAuthority(...)`.
- Public: `POST /api/v1/auth/{register,login,refresh,logout,verify-email,resend-verification,forgot-password,reset-password}`,
  `GET /.well-known/jwks.json`, `/v3/api-docs/**`, `/swagger-ui/**`, `/actuator/health/**`, `/actuator/info`, `/actuator/prometheus`.
- Errors are RFC 7807 `application/problem+json`: `type`, `title`, `status`, `detail`, `code`, `correlationId`
  (+ `errors[{field,message}]` for validation). 401 responses include `WWW-Authenticate: Bearer`.
- `X-Correlation-Id` is accepted (validated) or generated, echoed on the response, placed in MDC and logs
  (`[cid=...]`), outbox envelopes and Kafka headers.
- Redis fixed-window rate limit on register/login/forgot/resend.
- Never logged: passwords, access/refresh/reset/verification tokens, document numbers, tax ids. Emails are masked
  (`Masking`). Request DTO `toString()` methods mask sensitive fields.
- Tax id and KYC document numbers: HMAC-SHA256 with `IDENTITY_HASH_PEPPER` + last 4 only.

## 5. API

All paths are under `/api/v1` unless noted. "Auth" = authenticated with any valid token; permission checks are
`hasAuthority`. List endpoints use cursor pagination: `?limit=1..100 (default 20)&cursor=<opaque>` →
`{items, nextCursor, hasMore}`.

### Auth and profile

| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | `/auth/register` | public | `{email, password, fullName?}` → 201; creates CUSTOMER role + PENDING_KYC profile; `token` returned only when mail is disabled |
| POST | `/auth/verify-email` | public | `{token}` → 204 |
| POST | `/auth/resend-verification` | public | `{email}` → 200 generic message |
| POST | `/auth/login` | public | → `{accessToken, refreshToken, tokenType, expiresInSeconds, roles, customerStatus, ...}` |
| POST | `/auth/refresh` | public | rotation; reuse → 401 `REFRESH_TOKEN_REUSED` + family revoked |
| POST | `/auth/logout` | public | `{refreshToken}` → 204; revokes family |
| POST | `/auth/forgot-password` | public | generic message |
| POST | `/auth/reset-password` | public | revokes all refresh tokens |
| POST | `/auth/change-password` | Auth | revokes all refresh tokens |
| GET | `/users/me` | Auth | account, memberships, roles, customerStatus |
| GET | `/.well-known/jwks.json` (no prefix) | public | RSA public key set |

### Customers and KYC

| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | `/customers/me` | `profile:read` | own profile (tax id masked `******1234`) |
| PUT | `/customers/me` | `profile:write` | name, DOB, phone, address, taxId (locked after KYC approval) |
| GET | `/customers?status=&limit=&cursor=` | `customers:read` | staff list |
| GET | `/customers/{userId}` | `customers:read` | staff view |
| PUT | `/customers/{userId}/status` | `kyc:review` or `customers:manage` | `{status, reason}`; CLOSED needs `customers:manage` |
| POST | `/customers/me/kyc` | `profile:write` | `{documentType, documentNumber}` → 201 |
| GET | `/customers/me/kyc` | `profile:read` | own submissions (masked) |
| POST | `/customers/me/kyc/{submissionId}/documents` | `profile:write` | multipart `file`; PDF/JPEG/PNG ≤ 5 MB; max 5 per submission → 201 |
| GET | `/kyc/reviews?limit=&cursor=` | `kyc:review` | pending queue |
| GET | `/kyc/reviews/{submissionId}` | `kyc:review` | submission + document metadata |
| GET | `/kyc/reviews/{submissionId}/documents/{documentId}/content` | `kyc:review` | file download (audited) |
| POST | `/kyc/reviews/{submissionId}/approve` | `kyc:review` | → customer ACTIVE |
| POST | `/kyc/reviews/{submissionId}/reject` | `kyc:review` | `{reason}` |

### Administration

| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | `/admin/users/{userId}/roles` | `admin:all` | roles + effective permissions |
| POST | `/admin/users/{userId}/roles` | `admin:all` | `{role}` idempotent grant |
| DELETE | `/admin/users/{userId}/roles/{role}` | `admin:all` | last-admin guard |
| GET | `/admin/audit?limit=&cursor=` | `audit:read` | platform audit log |

### Organisations (membership checked in `OrgService`)

| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | `/orgs` | Auth | creator becomes ORG_ADMIN |
| GET | `/orgs` | Auth | caller's organisations |
| GET | `/orgs/{orgId}` | member | |
| POST | `/orgs/{orgId}/invites` | ORG_ADMIN | invite existing account |
| POST | `/orgs/invites/accept` | Auth (invited email) | |
| GET | `/orgs/{orgId}/members` | member | |
| PUT | `/orgs/{orgId}/members/{userId}/role` | ORG_ADMIN | last-admin guard |
| DELETE | `/orgs/{orgId}/members/{userId}` | ORG_ADMIN | last-admin guard |
| GET | `/orgs/{orgId}/audit` | ORG_ADMIN | |

OpenAPI: `GET /v3/api-docs`, Swagger UI `/swagger-ui.html` (bearer auth scheme `bearerAuth`; disabled by default
in `prod`). Postman: [`postman/identity-service.postman_collection.json`](postman/identity-service.postman_collection.json).

## 6. Events (`identity.events`)

Written to `outbox_events` in the same transaction as the state change; `OutboxRelay` publishes with key =
`aggregateId` (customer user id, so per-customer ordering is preserved), headers `eventId`, `eventType`,
`X-Correlation-Id`. Failed sends retry with exponential backoff and become `FAILED` after
`finflow.outbox.max-attempts`. Consumers must be idempotent on `eventId` (at-least-once delivery).

```json
{
  "eventId": "0f4c2b1e-...",
  "eventType": "identity.kyc.approved",
  "version": 1,
  "occurredAt": "2026-12-18T10:15:30.123Z",
  "source": "identity-service",
  "correlationId": "c0ffee-42",
  "aggregateType": "CUSTOMER",
  "aggregateId": "42",
  "customerUserId": 42,
  "payload": { "userId": 42 }
}
```

| eventType | When | payload |
|---|---|---|
| `identity.customer.registered` | registration | `userId`, `email`, `fullName` |
| `identity.kyc.submitted` | KYC submission | `userId` |
| `identity.kyc.approved` | employee approval | `userId` |
| `identity.kyc.rejected` | employee rejection | `userId`, `reason` |
| `identity.customer.status-changed` | any status transition (incl. KYC activation) | `userId`, `status` |

## 7. Configuration

| Variable | Default (local) | Purpose |
|---|---|---|
| `SERVER_PORT` | `18081` | HTTP port |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | `jdbc:mysql://127.0.0.1:3307/identity…` / `root` / `root` | MySQL (**required in prod**) |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / – | rate-limit store |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | outbox relay target |
| `IDENTITY_EVENTS_TOPIC` | `identity.events` | topic name |
| `OUTBOX_RELAY_ENABLED` / `OUTBOX_POLL_MS` | `true` / `500` | relay switch and poll interval |
| `IDENTITY_SIGNING_KEY_PATH` | `.local/identity/signing-key.pk8` | RSA PKCS#8 DER private key (**required in prod**) |
| `IDENTITY_GENERATE_KEY_IF_MISSING` | `true` (`false` in prod) | create key on first start |
| `JWT_ACCESS_EXPIRATION_MS` / `JWT_REFRESH_EXPIRATION_MS` | `900000` / `604800000` | token lifetimes |
| `IDENTITY_HASH_PEPPER` | dev-only value | HMAC pepper for tax id / document numbers, ≥ 16 chars (**required in prod**, never rotate casually) |
| `MAIL_ENABLED`, `MAIL_FROM`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS` | mail off | SMTP; when off, tokens are returned in responses (dev only) |
| `DOCUMENT_STORAGE_DIR` | `./data/identity-documents` | KYC file root (**required in prod**; container: `/var/lib/finflow/documents`) |
| `DOCUMENT_MAX_SIZE_BYTES` | `5242880` | upload limit |
| `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` | unset | create/promote an ADMIN at startup (only if both set) |
| `BOOTSTRAP_EMPLOYEE_EMAIL` / `BOOTSTRAP_EMPLOYEE_PASSWORD` | unset | same for BANK_EMPLOYEE |
| `RATE_LIMIT_MAX_ATTEMPTS` / `RATE_LIMIT_WINDOW_MS` | `10` / `600000` | auth endpoint throttling |
| `TRACING_SAMPLING_PROBABILITY` | `0.1` | Brave sampling |
| `SWAGGER_UI_ENABLED` | `false` in prod | expose Swagger UI |

`application-prod.properties` has **no defaults** for DB credentials, Redis host/password, Kafka, signing key, pepper
or document directory — startup fails fast if they are missing. Local overrides may go into an untracked
`application-local.properties`.

## 8. Run

```bash
# infrastructure (repo root)
docker compose up -d mysql redis kafka

# service
cd identity-service
source ../finflow-env.sh
BOOTSTRAP_ADMIN_EMAIL=admin@finflow.local BOOTSTRAP_ADMIN_PASSWORD='choose-a-long-password' \
  mvn -s ../maven-settings.xml spring-boot:run
```

Docker:

```bash
docker build -t finflow/identity-service .
docker run --rm -p 18081:18081 \
  -e DB_URL=jdbc:mysql://mysql:3306/identity -e DB_USERNAME=identity -e DB_PASSWORD=... \
  -e REDIS_HOST=redis -e KAFKA_BOOTSTRAP_SERVERS=kafka:9092 -e IDENTITY_HASH_PEPPER=... \
  -e IDENTITY_GENERATE_KEY_IF_MISSING=true \
  -v identity-documents:/var/lib/finflow/documents -v identity-keys:/var/lib/finflow/keys \
  finflow/identity-service
```

The image runs as uid `10001`, uses the `prod` profile, and has a `HEALTHCHECK` on `/actuator/health/liveness`.
Metrics: `GET /actuator/prometheus`.

## 9. Test

```bash
mvn -s ../maven-settings.xml test      # unit + Spring tests on H2 (Flyway off, Kafka excluded, outbox asserted in DB)
mvn -s ../maven-settings.xml verify    # + *IT via Failsafe: Testcontainers MySQL (Flyway + ddl validate) and Redis
```

| Test | Covers |
|---|---|
| `RefreshTokenRotationTest` | rotation within family, hashed storage, reuse revokes family, independent sessions, logout |
| `PermissionResolverTest` | exact blueprint role → permission mapping, org roles + `commerce:merchant` |
| `KycWorkflowTest` | submit/upload validation, approve → ACTIVE + events, reject/resubmit, self-review, HTTP permission checks |
| `CustomerStatusTransitionTest`, `CustomerStatusServiceTest` | lifecycle matrix, KYC gate, CLOSED permission, session revocation on BLOCKED |
| `AuthServiceTest`, `OrgService*Test`, `SecurityHttpTest`, `JwtServiceTest` | existing flows, JWT claims, problem+json security errors, key persistence |
| `IdentityFlowIT` | register → verify → login → refresh → reuse on real MySQL with the Flyway baseline (skipped without Docker) |

## 10. Limitations

- **KYC is simulated**: format checks, file validation and human review only — no OCR, liveness, sanctions/PEP
  screening or government registry lookups.
- Documents live on a local/mounted filesystem, unencrypted at rest beyond what the volume provides; no antivirus
  scanning. Use object storage + KMS + malware scanning for production.
- Access JWTs cannot be revoked before expiry (15 minutes); role/status changes take effect on next refresh.
- Single signing key; no automated key rotation with overlap.
- Outbox delivery is at-least-once; `FAILED` events need operator re-drive (reset `status`/`attempts`).
- Rate limiting trusts `X-Forwarded-For` from the gateway and is per-instance window semantics on Redis.
- Organisation permissions are a union across memberships; they are not scoped per organisation in the token.
