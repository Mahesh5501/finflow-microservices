# 16 — JWT, Refresh Token Rotation & JWKS

## Why it matters

Every request to a banking API must prove who the caller is, cheaply and verifiably, across seven services. Tokens
that live too long or can't be revoked turn a stolen laptop into a stolen account.

## Problem

- Server-side sessions require every service to call a session store on every request.
- Long-lived bearer tokens can't be revoked before expiry.
- Shared HMAC secrets (HS256) mean every verifying service can also **mint** tokens.
- Key rotation breaks all services if keys are hard-coded.

## Alternatives

| Option | Description |
|---|---|
| Server sessions + cookie | Opaque session id, state in Redis/DB |
| HS256 JWT | Symmetric shared secret |
| RS256/ES256 JWT + JWKS | Private key signs; public keys published for verifiers |
| Opaque token + introspection | Every service calls the auth server (OAuth2 introspection) |
| Refresh token: static | Same refresh token reused for its lifetime |
| Refresh token: rotating | One-time use; each refresh issues a new one |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Sessions | Instant revocation | Stateful, central dependency |
| HS256 | Simple, fast | Secret sprawl; any verifier can forge |
| RS256 + JWKS | Only identity can sign; key rotation via `kid` | Slightly larger/slower; revocation only via short TTL or denylist |
| Introspection | Real-time revocation | Extra hop per request |
| Static refresh | Simple | Stolen token valid for days undetected |
| Rotating refresh | Theft detection via reuse | Must handle races (parallel refresh) |

## How FinFlow implements it

| Item | Value |
|---|---|
| Access token | RS256 JWT, **15 min**, signed by identity (JJWT 0.12.6) |
| Claims | `sub` (userId), `email`, `roles`, `permissions` (`domain:action`), `orgIds`, `customerStatus`, `iss=finflow-identity`, `jti`, `iat`, `exp`, header `kid` |
| JWKS | `GET /.well-known/jwks.json` on identity (also routed publicly); verifiers cache keys and refetch on unknown `kid` |
| Refresh token | Opaque 256-bit random, **7 days**, stored as SHA-256 hash in `refresh_tokens` with `family_id` |
| Rotation | Each `/api/v1/auth/refresh` marks the old token `ROTATED` (`replaced_by`) and issues a new one in the same family |
| Reuse detection | Presenting a `ROTATED`/`REVOKED` token revokes the **whole family** and audits `REFRESH_TOKEN_REUSE` |
| Logout | Revokes the family; access token expires naturally within 15 min |

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: login issues token in new family
    ACTIVE --> ROTATED: refresh, new ACTIVE token same family
    ACTIVE --> REVOKED: logout or password change
    ACTIVE --> EXPIRED: 7 days
    ROTATED --> FAMILY_REVOKED: reuse detected
    FAMILY_REVOKED --> [*]
    REVOKED --> [*]
    EXPIRED --> [*]
```

Key rotation: identity publishes the new key in JWKS first (both `kid`s present), starts signing with it, and
removes the old key after the max access-token lifetime (15 min) has passed.

Verification in services: Spring Security resource server `NimbusJwtDecoder.withJwkSetUri(IDENTITY_JWKS_URL)`
with issuer and expiry validators (small clock skew allowance); `permissions` mapped to `GrantedAuthority`.

## Interview questions

1. **Why RS256 over HS256 in microservices?**
   Only the identity service holds the private key; other services verify with public keys and cannot forge tokens.

2. **How do you revoke a JWT?**
   Keep access tokens short, revoke the refresh token family, and for emergencies maintain a `jti` denylist or
   bump a per-user token version claim checked by services.

3. **What is refresh token reuse detection?**
   Refresh tokens are single-use. If an already-rotated token is presented, someone copied it; revoke the entire
   family, forcing re-login for both attacker and user.

4. **Why hash refresh tokens at rest?**
   A DB leak then doesn't yield usable tokens — same reasoning as password hashing (a fast hash is fine because the
   token has high entropy).

5. **What should not go into a JWT?**
   Secrets, PII beyond what's needed (no PAN, no full account numbers), anything large or frequently changing.
   JWTs are encoded, not encrypted.
