# 14 — API Gateway Patterns

## Why it matters

Clients should see one stable, secure API — not seven hosts with seven auth setups. The gateway centralises
edge concerns (authentication, throttling, CORS, routing, resilience) so services focus on business logic,
and it is the first line of defence for a financial API exposed to the internet.

## Problem

- Every service re-implementing CORS, rate limits and token checks slightly differently.
- Internal endpoints accidentally reachable from the internet.
- Clients coupled to internal topology (ports, service names).
- A failing backend causing cascading timeouts at the client.

## Alternatives

| Option | Description |
|---|---|
| Direct client → service | Each service public |
| Single API gateway | One reverse proxy with filters (Spring Cloud Gateway, Kong, Envoy) |
| Backend for Frontend (BFF) | A gateway per client type (web, mobile, partner) |
| Service mesh | Sidecars (Istio/Linkerd) handle mTLS, retries, traffic east-west |
| Cloud API management | Managed gateway (AWS API GW, Apigee) |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Direct | No extra hop | Duplicated concerns, larger attack surface |
| Single gateway | Consistent edge policy | Potential bottleneck/SPOF; risk of business logic creep |
| BFF | Client-tailored payloads | More components |
| Service mesh | Uniform east-west security/resilience | Operational complexity |
| Managed | No ops | Cost, vendor lock-in |

Anti-patterns: aggregation/business rules in the gateway, the gateway as the *only* security layer,
retrying non-idempotent requests.

## How FinFlow implements it

`api-gateway` — Spring Cloud Gateway 2025.0 (WebFlux) on port 18080.

| Concern | Implementation (`application.yml` / filters) |
|---|---|
| Routing | Path predicates per service; specific prefixes (`/api/v1/customer/wallet/**`) before broad ones (`/api/v1/customer/**`) |
| Authentication | JWT validated with identity JWKS; public routes: register, login, refresh, JWKS, health |
| Internal isolation | `RemoveRequestHeader=X-Internal-Token`; `/internal/**` never routed |
| Rate limiting | `RequestRateLimiter` with `rateLimitKeyResolver` (JWT `sub`, fallback IP) and Redis token bucket |
| Request size | `RequestSize` max 1 MB → 413 |
| CORS | allow-list from `CORS_ALLOWED_ORIGINS`; `DedupeResponseHeader` for CORS headers |
| Correlation | `X-Correlation-Id` generated/echoed |
| Resilience | Resilience4j `CircuitBreaker` per route (window 20, 50 % failure, 10 s open) with `forward:/fallback/<svc>`; `TimeLimiter` 5 s; HTTP client connect/response timeouts |
| Retries | `Retry` filter for **GET only** on 502/503/504, 2 retries, 50→200 ms |

```mermaid
flowchart LR
    C["Client"] --> F1["CORS"] --> F2["Correlation ID"] --> F3["JWT via JWKS"] --> F4["Strip X-Internal-Token"] --> F5["Size 1MB"] --> F6["Rate limit Redis"] --> R{"Route by path"}
    R --> S1["identity"]
    R --> S2["core-banking"]
    R --> S3["credit"]
    R --> S4["wallet"]
    R --> S5["notification"]
    R --> S6["commerce"]
```

Defence in depth: each service **re-validates** the JWT and enforces permissions + ownership — a compromised
container on the network cannot skip authorization by bypassing the gateway.

## Interview questions

1. **What belongs in a gateway and what doesn't?**
   Cross-cutting edge concerns (auth verification, throttling, routing, CORS, TLS, request limits). Not domain
   rules, aggregation of business data, or authorization on specific resources.

2. **Why validate JWTs in services too?**
   Zero trust: the network isn't a security boundary. It also lets services be called by other internal paths safely.

3. **Why only retry GET at the gateway?**
   GETs are safe/idempotent. Retrying a POST transfer could move money twice; clients retry POSTs with an
   idempotency key instead.

4. **How is the gateway not a single point of failure?**
   It's stateless (state in Redis), so run several replicas behind a load balancer with health checks and HPA.

5. **Gateway vs service mesh?**
   Gateway handles north-south (client → platform) traffic; a mesh handles east-west (service → service) with mTLS
   and policies. Large platforms use both.
