# 13 — Distributed Tracing & Correlation IDs

## Why it matters

A customer says "my wallet load failed at 10:42". That request touched the gateway, wallet, Kafka, core-banking,
Kafka again, wallet again and notification. Without one ID threading through all of it, support and incident
response become log archaeology. Auditors also expect to link an action to its downstream effects.

## Problem

- Each service logs independently; timestamps drift; there is no join key.
- Async hops (outbox → Kafka → consumer) break thread-local context.
- Clients can't report a useful reference when something fails.

## Alternatives

| Option | Description |
|---|---|
| Correlation ID header | One business-level ID per request/flow, propagated everywhere |
| W3C Trace Context (`traceparent`) | Trace + span IDs, parent/child timing |
| Vendor agents (APM) | Auto-instrumentation, SaaS backends |
| OpenTelemetry | Vendor-neutral SDK + collector, traces/metrics/logs |

## Trade-offs

| Option | Pros | Cons |
|---|---|---|
| Correlation ID | Trivial, human-friendly, survives async + DB storage | No timing tree |
| Trace context | Latency breakdown per hop | Sampling; needs a backend (Zipkin/Tempo/Jaeger) |
| APM agent | Rich, low effort | Cost, lock-in, agent overhead |
| OpenTelemetry | Standard, portable | Collector ops, configuration surface |

They are complementary: correlation ID for business/audit lookup (always recorded), trace IDs for performance
analysis (sampled).

## How FinFlow implements it

- **Gateway** `CorrelationIdGlobalFilter`: reuse inbound `X-Correlation-Id` if it is a valid UUID, otherwise
  generate one; add to the downstream request and echo it in the response.
- **Services** `CorrelationIdFilter` (servlet, highest precedence): put it in MDC key `correlationId`, echo in
  response, clear in `finally`. Log pattern includes `%X{correlationId}` and `%X{traceId}`.
- **REST clients** (commerce → wallet, credit → identity) use an interceptor that copies the header.
- **Kafka:** the outbox stores `correlation_id`; the relay sets header `X-Correlation-Id` and the envelope
  field `correlationId`. Consumers restore MDC from the envelope in a `RecordInterceptor` before the listener runs.
- **Persistence:** `journal_entries.correlation_id`, `wallet_journal.correlation_id`, `audit_log.correlationId`,
  so an auditor can find every journal a request created.
- **Errors:** every RFC 7807 problem body contains `correlationId`; customers quote it to support.
- **Tracing:** `micrometer-tracing-bridge-brave` creates trace/span IDs; Spring propagates `traceparent`/B3
  over HTTP and Kafka observation is enabled on templates/listeners. A Zipkin/Tempo exporter can be added without
  code changes.

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant W as wallet
    participant K as Kafka
    participant B as core-banking
    C->>G: POST load-from-bank
    G->>W: X-Correlation-Id c-123
    W->>W: MDC c-123, outbox correlation_id c-123
    W->>K: header X-Correlation-Id c-123
    K->>B: consumer restores MDC c-123
    B->>B: journal_entries.correlation_id c-123
    B->>K: reply carries c-123
    K->>W: saga completes, logs c-123
    W-->>C: response header X-Correlation-Id c-123
```

## Interview questions

1. **Correlation ID vs trace ID?**
   Correlation ID is a business-flow identifier, always kept and stored with data; trace ID identifies a sampled
   technical trace with spans and timings. Often they're the same value, but they serve different audiences.

2. **How do you propagate context across Kafka?**
   Put it in a message header and the envelope, then restore it into MDC/tracing context in a consumer interceptor.

3. **Should you trust an inbound correlation ID?**
   Accept it for linkage but validate format and length; never use it for authorization or as a DB key.

4. **Why clear MDC?**
   Servlet and consumer threads are pooled; stale MDC leaks the previous request's ID into unrelated logs.

5. **How would you trace a stuck saga?**
   Search logs by correlation ID, read saga row timestamps, check outbox status and consumer lag for the topics
   involved, then check the DLT.
