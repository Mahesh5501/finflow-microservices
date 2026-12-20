# 27 — Regulatory Considerations & What Is NOT Covered

## Why it matters

Working software is not a licensed bank. Interviewers (and auditors) respect engineers who know exactly where
the engineering ends and the compliance programme begins. Overclaiming compliance is itself a risk.

> **FinFlow makes no compliance claims.** It is not PCI DSS compliant, not RBI/PSD2/SOC 2/ISO 27001 certified, and
> not suitable for real money or real customer data. Rails, card networks, bureaus, KYC vendors and SMS gateways
> are simulated.

## Problem

Regulation spans people, process and technology. Code can *support* controls (audit logs, masking, access
control) but cannot by itself satisfy requirements like independent audits, licensed entities, incident reporting
timelines or data localisation.

## Alternatives (how real platforms approach compliance)

| Approach | Description |
|---|---|
| Build in-house controls + audit | Full ownership, full cost |
| Partner bank / BaaS | Licensed partner carries regulatory obligations; fintech integrates |
| Outsource sensitive scope | Card vault, KYC, payments to certified processors |
| Compliance-as-code | Policy checks in CI (IaC scanning, dependency scanning, evidence collection) |

## Trade-offs

- In-house: control and margin vs. years of effort and audit cost.
- Partner/outsourcing: speed and reduced scope vs. dependency, fees and less flexibility.
- Compliance-as-code: continuous evidence vs. it never replaces human-reviewed controls.

## How FinFlow implements it (what exists as engineering support)

| Area | What FinFlow has | Honest limit |
|---|---|---|
| Card data | PAN → last4 + HMAC token, no CVV storage, BCrypt PIN, masking | No certified vault/HSM, no network tokenization, no PCI scope segmentation, no ASV scans |
| Access control | RS256 JWT, RBAC permissions, ownership checks, internal token | No MFA/step-up auth, no device binding, no mTLS |
| Audit | `audit_log` per service with correlation IDs | Not tamper-evident (no WORM/hash chain), no SIEM, no retention policy enforcement |
| KYC | Document upload + manual review, hashed doc numbers | No real identity verification, liveness, sanctions/PEP screening |
| AML/CFT | — | No transaction monitoring, no STR/CTR reporting, no sanctions screening |
| Ledger integrity | Double-entry, immutable postings, reconciliation design | No regulatory reporting, no general ledger close process |
| Payments | Simulated external clearing with settlement/reversal | No NPCI/UPI/NEFT/SWIFT/card network integration or certification |
| Lending | Simplified EMI, FOIR, scoring | No fair-lending rules, KFS/APR disclosure, bureau reporting, collections rules |
| Data protection | Masking, least-privilege DB users, secrets via env | No encryption at rest configured, no key rotation, no consent management, no data residency, no right-to-erasure workflow |
| Resilience | Health checks, breakers, retries, DLT | No multi-AZ/region, no DR drills, no RPO/RTO guarantees |
| Security testing | Unit/IT/scenario tests | No pen test, no threat model sign-off, no SAST/DAST/SCA gating by default |

Regimes a real Indian or EU deployment would need to address (non-exhaustive, for orientation only):

- **Card data:** PCI DSS v4.0 (cardholder data environment, key management, logging, vulnerability management).
- **India (RBI):** banking/PPI licensing for wallets, KYC Master Direction, card tokenization and storage rules,
  digital lending guidelines, IT/cyber security frameworks, outsourcing rules, data localisation for payment data.
- **Data protection:** India DPDP Act 2023, EU GDPR — lawful basis, consent, minimisation, breach notification.
- **EU payments:** PSD2/PSD3 strong customer authentication (SCA), open banking APIs.
- **AML/CFT:** PMLA (India) / AMLD (EU) — customer due diligence, monitoring, suspicious transaction reporting.
- **Assurance:** SOC 2 / ISO 27001 for controls evidence; independent audits.

```mermaid
flowchart LR
    Eng["Engineering controls<br/>FinFlow demonstrates"] --> Proc["Processes<br/>change mgmt, access reviews, incident response"]
    Proc --> Org["Organisation<br/>licences, compliance officer, audits"]
    Org --> Cert["Certification / regulatory approval"]
    Eng -.->|"necessary but not sufficient"| Cert
```

## Interview questions

1. **Is a system "PCI compliant" because it doesn't store CVV and masks PAN?**
   No. PCI DSS covers network segmentation, key management, access reviews, logging, vulnerability management,
   policies and assessment by a QSA. Code practices are only part of it.

2. **How would you shrink PCI scope?**
   Use a certified vault or processor tokenization so most services only see tokens, and isolate the few components
   that touch PANs.

3. **What is missing for AML?**
   Sanctions/PEP screening at onboarding and payment time, rules/ML-based transaction monitoring, case management
   and regulatory reporting.

4. **How would you make audit logs tamper-evident?**
   Append-only storage (WORM/object lock), hash-chaining entries, shipping to a separate SIEM account with restricted
   access, and retention policies.

5. **What does data localisation mean for architecture?**
   Regulated data must be stored (and sometimes processed) in-country; it constrains cloud regions, backups, logs,
   analytics pipelines and third-party SaaS choices.
