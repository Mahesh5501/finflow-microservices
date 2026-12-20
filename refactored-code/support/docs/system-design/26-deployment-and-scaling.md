# 26 — Deployment & Scaling (Compose → Kubernetes, HPA, Zero-Downtime Migrations)

## Why it matters

Banks deploy during business hours now; customers expect 24×7 service. Deployments must not drop requests,
corrupt schemas or require coordinated "big bang" releases across services.

## Problem

- Compose is single-host: no self-healing across nodes, no rolling updates, no autoscaling.
- A migration that renames a column breaks the old pods still serving traffic during a rolling deploy.
- Scaling consumers beyond partition count does nothing; scaling schedulers naively runs jobs twice.

## Alternatives

| Platform | Description |
|---|---|
| Docker Compose | Single-host dev/demo orchestration |
| Kubernetes | Declarative orchestration, rolling updates, HPA, service discovery |
| Managed containers (ECS, Cloud Run) | Less control, less ops |
| VMs + scripts | Legacy, slow, manual |

| Release strategy | Description |
|---|---|
| Rolling update | Replace pods gradually |
| Blue/green | Two environments, switch traffic |
| Canary | Small % of traffic to new version, then expand |

## Trade-offs

| Choice | Pros | Cons |
|---|---|---|
| Compose | Simple, fast local loop | No HA, no autoscaling |
| Kubernetes | HA, autoscale, ecosystem | Complexity, needs platform skills |
| Rolling | Cheap | Old and new versions coexist → compatibility required |
| Blue/green | Instant rollback | Double capacity; shared DB still needs compatible schema |
| Canary | Limits blast radius | Needs traffic splitting and good metrics |

## How FinFlow implements it

**Today (compose):** one `docker-compose.yml` with healthchecks, `depends_on: service_healthy`, memory limits,
`.env` secrets, named volumes, Prometheus/Grafana. See [HLD §4](../architecture/HLD.md#4-deployment-view-docker-compose).

**Target (Kubernetes) mapping:**

| Compose element | Kubernetes equivalent |
|---|---|
| service container | `Deployment` (stateless services) + `Service` |
| healthcheck | `readinessProbe` `/actuator/health/readiness`, `livenessProbe` `/actuator/health/liveness`, `startupProbe` |
| `.env` secrets | `Secret` (from external secret manager), `ConfigMap` for non-secrets |
| ports 18080 | `Ingress` / Gateway API → api-gateway only; other services `ClusterIP` |
| mysql / kafka / redis | Managed services (RDS/Cloud SQL, MSK/Confluent, ElastiCache) or operators |
| prometheus/grafana | kube-prometheus-stack, `ServiceMonitor` per service |
| memory limit | `resources.requests/limits` |
| `INTERNAL_API_TOKEN` | mTLS via service mesh or NetworkPolicy + token |

**Scaling:**

- `HorizontalPodAutoscaler` on CPU + RPS (custom metric) for gateway, identity, core-banking; min 2 replicas,
  `PodDisruptionBudget` `minAvailable: 1`.
- Kafka consumers scale to partition count (raise from 3 to e.g. 12 first); KEDA can scale on consumer lag.
- Schedulers (outbox relay, settlement, billing, saga timeout) are safe on N replicas because they claim rows
  with `FOR UPDATE SKIP LOCKED`; batch jobs like billing additionally use a unique key per period or ShedLock.
- Graceful shutdown: `server.shutdown=graceful`, `preStop` sleep so the load balancer drains before SIGTERM;
  Kafka consumers commit and leave the group.

**Zero-downtime Flyway migrations (expand → migrate → contract):**

```mermaid
flowchart LR
    A["Release N: expand<br/>add nullable column or new table"] --> B["Release N+1: write both old and new, backfill in batches"]
    B --> C["Release N+2: read new, stop writing old"]
    C --> D["Release N+3: contract<br/>drop old column"]
```

- Never rename/drop in the same release that stops using a column; old pods still run during rollout.
- Backfills in small batches outside the migration transaction to avoid long locks; add indexes with
  `ALGORITHM=INPLACE, LOCK=NONE` where MySQL allows.
- Flyway runs at startup with `ddl-auto=validate`; in K8s prefer a pre-deploy `Job` so N replicas don't race
  (Flyway also uses a lock table).
- Event contracts follow the same expand/contract discipline (topic 12).

## Interview questions

1. **How do you rename a column with zero downtime?**
   Add the new column, dual-write, backfill, switch reads, stop writing the old one, then drop it in a later release.

2. **Why can't you just scale Kafka consumers with HPA?**
   Parallelism is capped by partitions; extra consumers sit idle. Scale partitions first (planning for key
   re-mapping) and scale on lag.

3. **How do you avoid a scheduled job running on every replica?**
   Make jobs claim work with `SKIP LOCKED` rows or a distributed lock (ShedLock/leader election), and make them
   idempotent.

4. **Readiness vs liveness probe?**
   Readiness removes a pod from traffic when it can't serve (e.g. DB down); liveness restarts a stuck process.
   Don't tie liveness to dependencies, or one DB blip restarts everything.

5. **Blue/green with a shared database?**
   Both colours share the schema, so migrations must be backward compatible; switching traffic is easy, rolling
   back the schema is not.
