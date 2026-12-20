# 18 — PII/PCI Data Masking & Tokenization

## Why it matters

Card numbers, CVVs, PINs, account numbers, ID documents and contact details are the crown jewels for fraudsters.
Leaks usually happen through the side doors: logs, error messages, analytics events, backups. Minimising where
sensitive data exists shrinks breach impact and compliance scope.

> FinFlow **simulates** a card vault. This is a design illustration, not a PCI DSS-compliant implementation.

## Problem

- `log.info("Request: {}", request)` dumps the PAN into log aggregation forever.
- Storing CVV at all is forbidden by card network rules after authorization.
- Events broadcast to many consumers multiply the places data lives.
- Support staff seeing full data they don't need.

## Alternatives

| Technique | Description | Reversible? |
|---|---|---|
| Masking | Display partial value (`411111******1111`) | No (display only) |
| Hashing (plain) | SHA-256 of value | No, but guessable for low-entropy data like PAN |
| Keyed hashing (HMAC) | HMAC-SHA256 with secret key → deterministic token | No without key; enables lookup |
| Encryption (AES-GCM) | Ciphertext with managed key (KMS/HSM) | Yes, with key |
| Vault tokenization | Random token ↔ PAN mapping in a separate, hardened vault | Yes, only via vault |
| Format-preserving encryption | Ciphertext looks like a PAN | Yes |

## Trade-offs

| Technique | Pros | Cons |
|---|---|---|
| Masking | Simple, great for UI/logs | Not storage protection |
| Plain hash | Simple | PAN space is small → brute-forceable |
| HMAC | Deterministic lookup, no reversal | Key compromise exposes mapping; no way to recover PAN |
| Encryption | Recoverable | Key management is the hard part |
| Vault | Shrinks scope to one component | Extra service, availability dependency |
| FPE | Legacy-schema friendly | Complex, standards-sensitive |

## How FinFlow implements it

| Data | Storage | Display / logs / events |
|---|---|---|
| Card PAN | `cards.last4` + `cards.pan_token` = HMAC-SHA256(PAN, `CARD_PAN_HMAC_KEY`) — full PAN never persisted | `Masking.pan(..)` → `411111******1111`; events carry `cardLast4` only |
| CVV | **Never stored** (shown once at issuance in the simulated flow) | never logged |
| PIN | `cards.pin_hash` BCrypt (salted), `pin_attempts` | never logged, never returned |
| Account number | full in `accounts.account_number` (system of record) | `Masking.account(..)` → last 4; `accountNumberMasked` in events |
| Email | identity only; notification read model | `Masking.email(..)` → `j***@d***.com` |
| Phone | identity; notification contact | masked in `sms_outbox.phone_masked` |
| KYC document numbers | `kyc_documents.doc_number_hash` (keyed hash); files on a private volume with SHA-256 integrity | never in events |
| Passwords / tokens / OTP | BCrypt / SHA-256 hashes | never logged |

Controls:

- `Masking` utility duplicated per service; DTO `toString()` overridden for sensitive records; a logback
  converter masks 13–19 digit sequences as a safety net.
- `audit_log.details` contains identifiers and outcomes, never PII values.
- Error responses never echo request bodies.
- `CARD_PAN_HMAC_KEY` comes only from env (`.env`), required at startup (`${CARD_PAN_HMAC_KEY:?}`).
- Outbox payload review: blueprint states payloads contain no secrets/PAN.

```mermaid
flowchart LR
    PAN["PAN in request memory"] --> H["HMAC-SHA256 with CARD_PAN_HMAC_KEY"]
    H --> T["cards.pan_token"]
    PAN --> L4["last 4 digits"] --> DB["cards.last4"]
    PAN -.-> X["discarded after request"]
```

What a real system adds: HSM/KMS-managed keys with rotation, a segmented vault service with its own network zone,
encryption at rest for DB and backups, tokenization by the card network, and quarterly scope reviews.

## Interview questions

1. **Why HMAC instead of SHA-256 for PAN?**
   PANs have low entropy (BIN + Luhn); a plain hash is brute-forceable in minutes. A secret key prevents offline
   guessing.

2. **Can you store the CVV encrypted?**
   No — card network rules prohibit storing CVV after authorization, encrypted or not.

3. **Masking vs tokenization?**
   Masking hides data for display; tokenization replaces it in storage/processing with a surrogate so most systems
   never touch the real value.

4. **How do you stop PII leaking into logs?**
   Typed DTOs with safe `toString`, structured logging of chosen fields only, log-pattern masking as a backstop,
   and reviews/tests that grep logs for patterns.

5. **How does tokenization reduce PCI scope?**
   Systems that only see tokens (not PANs) can be argued out of the cardholder data environment, leaving only the
   vault and its direct connections in scope.
