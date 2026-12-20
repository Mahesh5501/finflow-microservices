# 17 — RBAC & Ownership Authorization

## Why it matters

The most common serious API vulnerability is **Broken Object Level Authorization** (OWASP API #1): a logged-in
customer changes `/accounts/101` to `/accounts/102` and reads someone else's balance. Role checks alone don't
stop that.

## Problem

- "Has role CUSTOMER" says nothing about *which* account.
- Hard-coding roles in `@PreAuthorize("hasRole('ADMIN')")` scatters policy and makes new roles painful.
- Employees need broad read access; only some need write access; admins need everything but must be audited.

## Alternatives

| Model | Description |
|---|---|
| RBAC (roles) | Users → roles → permissions |
| Permission-based RBAC | Code checks fine-grained permissions, roles are bundles |
| ABAC | Policies over attributes (owner, amount, branch, time) |
| ReBAC | Relationship graph (Zanzibar/OpenFGA): user → member of → org → owns → order |
| Policy engine | Externalised policy (OPA/Cedar) |

## Trade-offs

| Model | Pros | Cons |
|---|---|---|
| Role checks | Simple | Coarse, role explosion |
| Permissions | Stable code, flexible bundling | Still no per-object rule |
| ABAC | Expressive (limits, ownership) | Harder to reason about/test |
| ReBAC | Great for sharing/orgs | Extra system, consistency of relation data |
| Policy engine | Central, auditable | Latency, operational dependency |

## How FinFlow implements it

Two layers: **permission gates the endpoint, ownership gates the row.**

Permissions (identity `identity.authorization.role.<ROLE>=...`, emitted in the JWT `permissions` claim):

| Role | Permissions (summary) |
|---|---|
| CUSTOMER | `profile:*`, `accounts:read/write`, `cards:read/write`, `loans:read/write`, `wallet:read/write`, `commerce:read/write`, `notifications:read/write` |
| BANK_EMPLOYEE | Customer read perms + `kyc:review`, `accounts:manage`, `cards:manage`, `loans:manage`, `wallet:manage`, `customers:read`, `notifications:read` |
| ADMIN | All above + `admin:all`, `audit:read`, `customers:manage` |
| Merchant org roles | `ORG_ADMIN`, `FINANCE_OPERATOR`, `MEMBER` add `commerce:merchant` scoped by `orgIds` |

```java
@PreAuthorize("hasAuthority('accounts:read')")
@GetMapping("/api/v1/accounts/{id}")
public AccountView get(@PathVariable long id, CurrentUser user) {
    return accountService.getForCaller(id, user);   // ownership inside
}

// AccountService
Account a = repo.findById(id).orElseThrow(NotFound::new);
if (!a.isOwnedBy(user.id()) && !user.has("accounts:manage")) {
    throw new NotFound();            // 404, not 403: don't leak existence
}
```

- Ownership lives in the **service layer**, next to the data, not in controllers or the gateway.
- `*:manage` permissions bypass ownership for employees; every such access writes `audit_log`
  (actor, action, resource, result, correlationId).
- Merchant endpoints check that `order.merchantOrgId ∈ jwt.orgIds` and `commerce:merchant`.
- Internal endpoints (`/internal/v1/**`) use `X-Internal-Token` and a separate `SecurityFilterChain`; they receive
  the user id explicitly and **still** verify ownership (wallet checks the wallet belongs to `customerUserId`).
- Core-banking checks account ownership for saga commands (`not owner` → `banking.wallet-load.failed`).
- `customerStatus` claim + local projection blocks money movement for `SUSPENDED`/`CLOSED` customers.

## Interview questions

1. **What is BOLA/IDOR and how do you prevent it?**
   Accessing another user's object by changing an id. Prevent with a per-object ownership check in the service
   layer for every read and write, plus non-guessable ids where possible.

2. **403 or 404 for someone else's resource?**
   404 — it avoids confirming the resource exists. 403 is fine for "you may see it but not do this action".

3. **Roles or permissions in code?**
   Permissions. Roles are configuration bundles; code should ask "can this caller do `accounts:write`?".

4. **Stale permissions in a JWT?**
   Tokens live 15 minutes, so changes take effect on the next refresh; for urgent revocation, revoke the refresh
   family and use a denylist/version check.

5. **How do employees access customer data safely?**
   Least-privilege permissions, explicit `*:manage`/`customers:read` grants, audit every access, and mask PII in
   responses unless a specific reveal permission is used.
