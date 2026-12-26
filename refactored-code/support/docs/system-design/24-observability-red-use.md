# 24 — Observability (RED/USE Metrics, Prometheus/Grafana, Alerts)

## Why it matters

Payments failing silently is worse than failing loudly. Observability lets you answer "is the platform healthy,
and if not, where and why?" within minutes — and proves to stakeholders that money flows are working.

## Problem

- Dashboards full of CPU graphs that don't say whether customers can transfer money.
- Alert fatigue from cause-based alerts ("CPU 80 %") that don't affect users.
- Async flows (outbox, sagas, consumers) invisible to HTTP metrics.

## Alternatives

| Method | Focus |
|---|---|
| RED (Rate, Errors, Duration) | Request-driven services |
| USE (Utilisation, Saturation, Errors) | Resources: CPU, memory, pools, disks, queues |
| Four golden signals | Latency, traffic, errors, saturation |
| SLI/SLO + error budgets | User-centric reliability targets |
| Business KPIs | Transfers/min, saga completion rate, DLT depth |

Tooling: Prometheus + Grafana (pull, open source), OpenTelemetry Collector, hosted APM, ELK/Loki for logs,
Zipkin/Tempo for traces.

## Trade-offs

| Choice | Pros | Cons |
|---|---|---|
| Prometheus pull | Simple, service discovery | Not for per-event data; cardinality limits |
| Push/OTLP | Works for short-lived jobs | Collector to operate |
| Symptom-based alerts | Fewer, meaningful pages | Need good SLIs |
| Cause-based alerts | Early warning | Noisy; use as tickets, not pages |
| High-cardinality labels (userId) | Detail | Explodes TSDB — never label by user/account |

## How FinFlow implements it

- Every service exposes `/actuator/prometheus` (Micrometer); Prometheus scrapes `finflow-services` every 15 s with a
  `service` label (`infrastructure/prometheus/prometheus.yml`), 7-day retention.
- Grafana is provisioned (`infrastructure/grafana/provisioning`) with the Prometheus datasource and dashboard
  `infrastructure/grafana/dashboards/finflow-overview.json`.

RED per service (PromQL):

```promql
sum by (service) (rate(http_server_requests_seconds_count[5m]))                                  # Rate
sum by (service) (rate(http_server_requests_seconds_count{status=~"5.."}[5m]))                   # Errors
histogram_quantile(0.95, sum by (service, le) (rate(http_server_requests_seconds_bucket[5m])))   # Duration p95
```

USE: `jvm_memory_used_bytes`, `jvm_threads_live_threads`, `hikaricp_connections_active` / `_pending`,
`process_cpu_usage`, Kafka consumer lag (`kafka_consumer_fetch_manager_records_lag_max`).

Alert rules (`infrastructure/prometheus/alerts.yml`):

| Alert | Expression summary | For | Severity |
|---|---|---|---|
| `ServiceDown` | `up == 0` | 1 m | critical |
| `High5xxRate` | 5xx / total > 5 % | 5 m | warning |
| `HighP95Latency` | p95 > 1 s | 10 m | warning |
| `CircuitBreakerOpen` | `resilience4j_circuitbreaker_state{state="open"} == 1` | 1 m | warning |
| `JvmHeapPressure` | heap used / max > 90 % | 10 m | warning |

Recommended business metrics (custom Micrometer meters):

| Metric | Type | Why |
|---|---|---|
| `finflow_transfers_total{type,result}` | counter | money flow health |
| `finflow_outbox_pending` / `finflow_outbox_oldest_age_seconds` | gauge | relay stuck |
| `finflow_saga_pending_age_seconds` | gauge | stuck bank↔wallet sagas |
| `finflow_dlt_messages_total{topic}` | counter | poison messages |
| `finflow_idempotent_replays_total` | counter | client retry behaviour |

Logs: correlation ID + trace ID in every line, masked PII; traces via Micrometer Tracing (Brave).

Example SLO: 99.5 % of internal transfers succeed (non-4xx) with p95 < 800 ms over 30 days.

## Interview questions

1. **RED vs USE?**
   RED describes how a service serves requests (rate, errors, duration); USE describes how a resource is coping
   (utilisation, saturation, errors). Use RED for services and USE for pools, CPU, queues.

2. **Why alert on symptoms rather than causes?**
   Symptoms (errors, latency) reflect user impact; causes (CPU) often don't, creating noise and fatigue.

3. **Why not label metrics by accountId?**
   Each label value creates a time series; unbounded cardinality overwhelms Prometheus. Use logs/traces for
   per-entity detail.

4. **How do you monitor async flows?**
   Consumer lag, outbox pending age, saga pending age, DLT counts — gauges on the backlog, not just HTTP metrics.

5. **Why histograms for latency?**
   Percentiles can be aggregated across instances from histogram buckets; averages hide tail latency.
