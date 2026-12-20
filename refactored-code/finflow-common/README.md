# finflow-common

Shared library for the seven FinFlow platform services. It has no database, no domain entities, and no runnable application. Each service stays independently deployable.

| Package | Responsibility |
|---|---|
| `com.finflow.common.observability.CorrelationIds` | `X-Correlation-Id` header, MDC key `correlationId`, log-safe inbound values |
| `com.finflow.common.money.MoneyAmounts` | Wallet scale 2, ledger scale 4, `HALF_EVEN` rounding |

Install it into the local Maven repository before building a service that depends on it:

```bash
cd finflow-common
mvn -B -DskipTests install
```

Services depend on `com.finflow:finflow-common:1.0.0`. Service classes keep their existing names and delegate to this library, so call sites do not change.
