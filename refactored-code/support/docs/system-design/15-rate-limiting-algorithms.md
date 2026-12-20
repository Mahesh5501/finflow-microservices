# 15 — Rate Limiting Algorithms

## Why it matters

Rate limiting protects availability (a buggy client or bot can't exhaust resources), cost, and security (slows
credential stuffing, OTP brute force and card-testing attacks). In banking, login and OTP endpoints need much
stricter limits than balance reads.

## Problem

- Unlimited login attempts enable password spraying.
- One tenant's burst degrades latency for all others.
- Per-instance in-memory limits don't work once you run N gateway replicas.

## Alternatives

| Algorithm | How it works |
|---|---|
| Fixed window counter | Count per key per minute window; reset at boundary |
| Sliding window log | Store each request timestamp; count in last N seconds |
| Sliding window counter | Weighted blend of current and previous window counts |
| Token bucket | Bucket refills at rate r up to capacity b; each request takes a token |
| Leaky bucket | Requests queue and drain at constant rate |
| Concurrency limiter | Cap in-flight requests rather than rate |

## Trade-offs

| Algorithm | Burst handling | Memory | Accuracy | Notes |
|---|---|---|---|---|
| Fixed window | 2× burst at boundary | O(1) | Low | Simplest |
| Sliding log | Exact | O(requests) | Exact | Expensive at scale |
| Sliding counter | Smooth | O(1) | Approximate | Good default |
| Token bucket | Allows bursts up to b, then steady r | O(1) | Good | Most common for APIs |
| Leaky bucket | Smooths output, no bursts | O(queue) | Good | Adds latency |
| Concurrency | Protects slow backends | O(1) | n/a | Complements rate limits |

Distributed concerns: state must be shared (Redis) and updated atomically (Lua script), and the limiter should
fail **open** or **closed** by policy if Redis is down.

## How FinFlow implements it

- Gateway default filter `RequestRateLimiter` with Spring Cloud Gateway's `RedisRateLimiter` (token bucket
  implemented as an atomic Redis Lua script).
- Key: `rateLimitKeyResolver` → JWT `sub` for authenticated calls, peer IP for anonymous ones
  (`deny-empty-key: false` because the resolver always falls back).
- Replenish rate, burst capacity and requested tokens come from `GatewayProperties` (env-configurable).
- Response on limit: `429 Too Many Requests` with `X-RateLimit-Remaining`, `X-RateLimit-Burst-Capacity`,
  `X-RateLimit-Replenish-Rate` headers.
- Redis keys: `request_rate_limiter.{key}.tokens` and `.timestamp`, with TTL ≈ 2 × fill time.
- Application-level throttles complement the gateway: identity locks an account after repeated failed logins and
  rate-limits OTP issuance; credit limits PIN attempts (`pin_attempts`, block after 3).

```mermaid
flowchart TD
    A["request, key = sub or IP"] --> B["Lua: tokens = min capacity, tokens + elapsed x rate"]
    B --> C{"tokens >= requested?"}
    C -->|yes| D["tokens -= requested, allow"]
    C -->|no| E["429 Too Many Requests"]
```

Production extensions: tighter per-route limits (`/api/v1/auth/login` by IP **and** by email), per-merchant
quotas, and a global concurrency limit in front of core-banking.

## Interview questions

1. **Token bucket vs leaky bucket?**
   Token bucket permits bursts up to capacity then enforces an average rate; leaky bucket enforces a constant output
   rate by queueing. APIs usually prefer token bucket for user-friendliness.

2. **Why Redis + Lua?**
   Limits must be shared across gateway replicas, and read-modify-write must be atomic; a Lua script executes
   atomically in Redis.

3. **What if Redis is down?**
   Decide per route: fail open for reads (availability), fail closed or fall back to local limits for sensitive
   endpoints like login.

4. **How do you rate limit login?**
   Multiple keys: per IP, per account identifier, and global; add progressive delays and lockouts, plus CAPTCHA
   after thresholds.

5. **Fixed window problem?**
   A client can send the full quota at 00:59 and again at 01:00 — double the intended rate in two seconds.
