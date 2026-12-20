# 25 — Testing Strategy

## Why it matters

A bug in a ledger is not a UI glitch — it's lost or duplicated money. Fintech testing must prove invariants
(balances reconcile, duplicates don't double-post, concurrency doesn't overdraw) under the failure modes that
actually happen in production: retries, redelivery, races and partial outages.

## Problem

- Unit tests with mocks pass while SQL locking, Flyway migrations or Kafka serialization fail in real life.
- H2 behaves differently from MySQL (locking, `SKIP LOCKED`, JSON, check constraints).
- Cross-service contracts drift silently.
- Happy-path tests never exercise duplicate requests or redelivered messages.

## Alternatives

| Layer | Tooling | Scope |
|---|---|---|
| Unit | JUnit 5, Mockito | Pure domain logic: EMI, billing math, masking, Luhn |
| Slice | `@WebMvcTest`, `@DataJpaTest` (H2), `spring-security-test` | Controller validation, security rules, repositories |
| Integration | Testcontainers MySQL + Kafka, `@SpringBootTest` | Flyway, locking, outbox relay, consumers |
| Contract | Spring Cloud Contract / Pact, JSON samples | REST and event schemas between services |
| End-to-end | Compose stack + Postman/Newman | User journeys through the gateway |
| Scenario / chaos | Concurrency harness, Toxiproxy, killing containers | Races, redelivery, outages |

## Trade-offs

| Layer | Speed | Confidence | Flakiness risk |
|---|---|---|---|
| Unit | ms | Logic only | Low |
| Slice (H2) | s | Wiring + validation | Low |
| Testcontainers | 10s of s | Real DB/broker semantics | Medium (Docker needed) |
| Contract | s | Seams | Low |
| E2E | minutes | Whole system | High |
| Chaos | minutes | Failure handling | Medium |

Aim for a pyramid: many unit tests, solid slice tests, focused Testcontainers ITs for money paths, a thin E2E layer.

## How FinFlow implements it

Conventions (blueprint §2):

- Unit + slice tests run with surefire; `*IT.java` integration tests run with **failsafe** during
  `mvn -B -s ../maven-settings.xml verify`.
- ITs are annotated `@Testcontainers(disabledWithoutDocker = true)` and use Testcontainers **1.21.4**
  (`mysql`, `kafka`) with `spring-boot-testcontainers` `@ServiceConnection`; Flyway runs for real.
- Slices may use H2 with `spring.flyway.enabled=false` + `ddl-auto=create-drop`.

Must-have scenario tests:

| Scenario | Assertion |
|---|---|
| **Concurrent withdrawals** — 20 threads withdraw 100 from a 1,000 balance (`CountDownLatch` start gate) | exactly 10 succeed, balance 0, never negative, Σdebits = Σcredits |
| **Opposite transfers** A→B and B→A in parallel | no deadlock failure surfaced (ordered locks), totals conserved |
| **Duplicate transfer** — same `Idempotency-Key`, same body, twice (also in parallel) | one journal, identical responses, second flagged replay |
| **Key reuse** — same key, different amount | 409 `IDEMPOTENCY_KEY_REUSED` |
| **Kafka redelivery** — publish the same `banking.wallet-load.requested` envelope twice / new eventId same sagaId | one journal, one reply type, wallet credited once |
| **Outbox crash window** — relay sends, fails before marking PUBLISHED | duplicate published; consumer state unchanged |
| **Poison message** — invalid JSON on a topic | lands on `<topic>.DLT` after retries, partition continues |
| **Unload compensation** — core-banking replies failed | saga `COMPENSATED`, wallet balance restored |
| **Saga timeout** — no reply | `SagaTimeoutJob` re-publishes same sagaId |
| **External transfer failure** | reversing journal, original `REVERSED`, customer balance restored |
| **Authorization** — customer A reads account of B | 404; employee with `accounts:manage` allowed + audited |
| **Billing / EMI golden files** | known statements and schedules match to the paisa |

```java
@Test
void concurrentWithdrawalsNeverOverdraw() throws Exception {
    long id = fixtures.accountWithBalance("1000.00");
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> results = IntStream.range(0, 20)
        .mapToObj(i -> pool.submit(() -> { start.await(); return client.withdraw(id, "100.00", UUID.randomUUID()); }))
        .toList();
    start.countDown();
    long ok = results.stream().filter(f -> status(f) == 201).count();
    assertThat(ok).isEqualTo(10);
    assertThat(ledger.balance(id)).isEqualByComparingTo("0.00");
    assertThat(ledger.unbalancedJournals()).isEmpty();
}
```

Contract tests: each consumer keeps sample envelopes per `eventType`/`version` from the blueprint and asserts it
parses them; producers assert their outbox payloads match the same samples. Postman collections per service
act as smoke E2E via the gateway.

Chaos (manual/nightly): stop `core-banking-service` during wallet loads (sagas stay PENDING, then complete),
stop Kafka (outbox backlog grows, drains after restart), add latency with Toxiproxy to trip `walletCb`.

## Interview questions

1. **Why Testcontainers instead of H2 for money paths?**
   Locking, isolation, `SKIP LOCKED`, constraints and Flyway SQL are database-specific; H2 can pass tests that
   MySQL would fail.

2. **How do you test for race conditions?**
   Start many threads behind a latch against a real DB, repeat the test, and assert invariants (no negative balance,
   balanced ledger) rather than specific interleavings.

3. **How do you test idempotent consumers?**
   Deliver the same record twice (and a re-published command with a new event id); assert exactly one side effect.

4. **What's a contract test?**
   A test that pins the agreed request/response or event schema between producer and consumer so either side fails
   its build when it breaks the contract.

5. **What would you test first in a new payments service?**
   Ledger invariants, idempotency, concurrency and authorization — the failures that lose money or leak data.
