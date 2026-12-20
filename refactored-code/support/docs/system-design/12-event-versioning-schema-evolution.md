# 12 — Event Versioning & Schema Evolution

## Why it matters

Events outlive code. A consumer deployed last month must read events produced today, and a replay from the DLT
may deliver events produced by last month's producer. Breaking an event contract silently breaks downstream
money flows.

## Problem

- Renaming `amount` to `value` breaks every consumer reading `amount`.
- Changing a type (`amount` number → string) fails deserialization → DLT flood.
- Consumers and producers deploy independently; there is no "deploy both at once".

## Alternatives

| Option | Description |
|---|---|
| JSON + tolerant reader | Ignore unknown fields, defaults for missing ones |
| Version field in envelope | `eventType` + `version` |
| Version in type/topic name | `banking.transaction.posted.v2` or a new topic |
| Schema registry (Avro/Protobuf) | Enforced compatibility modes (BACKWARD, FORWARD, FULL) |
| Upcasters | Convert old versions to the latest shape on read |

## Trade-offs

| Option | Safety | Tooling | Notes |
|---|---|---|---|
| JSON tolerant reader | Medium | None | Relies on discipline and contract tests |
| Version field | Medium-high | None | Consumers branch on version |
| New topic per version | High | None | Dual publishing during migration |
| Schema registry | High | Registry + codegen | Compatibility checked at produce time |
| Upcasters | High | Code | Keeps handlers simple |

Compatibility vocabulary:

- **Backward compatible:** new consumers can read old events (add optional fields).
- **Forward compatible:** old consumers can read new events (ignore unknown fields).
- **Full:** both. Aim for full on every change.

## How FinFlow implements it

Envelope (blueprint §5):

```json
{
  "eventId": "uuid", "eventType": "banking.transaction.posted", "version": 1,
  "occurredAt": "2026-12-18T09:00:00Z", "source": "core-banking-service",
  "correlationId": "uuid", "aggregateType": "ACCOUNT", "aggregateId": "ACC-...",
  "customerUserId": 42, "payload": { }
}
```

Rules:

1. **Additive only within a major version:** add optional payload fields; never rename, remove or retype.
2. **Consumers ignore unknown fields** (`FAIL_ON_UNKNOWN_PROPERTIES=false`) and **unknown event types** (log at
   debug and ack).
3. **Breaking change = new `version`.** Producer dual-publishes v1 and v2 (two outbox rows) until every consumer
   handles v2, then stops v1. Consumers that see a version they don't support ignore or DLT it by policy.
4. Payload field lists in the blueprint are the **contract**; contract tests in each consumer assert they can
   parse sample payloads of every supported version.
5. Payloads carry no secrets/PAN, only `cardLast4`, masked account numbers.
6. Event types are past-tense facts (`*.completed`, `*.posted`); commands are imperative on `banking.commands`
   (`*.requested`).

```mermaid
flowchart LR
    P["producer v2 code"] --> O1["outbox row version 1"]
    P --> O2["outbox row version 2"]
    O1 --> T["banking.events"]
    O2 --> T
    T --> C1["old consumer: handles v1, ignores v2"]
    T --> C2["new consumer: handles v2, ignores v1"]
```

Future step: adopt a schema registry with JSON Schema/Avro and `FULL_TRANSITIVE` compatibility in CI.

## Interview questions

1. **How do you add a field to an event safely?**
   Add it as optional with a sensible default; old consumers ignore it, new consumers handle its absence in old events.

2. **How do you rename a field?**
   You don't, in place. Add the new field, populate both, migrate consumers, then bump version and drop the old one.

3. **Why ignore unknown event types?**
   Producers can add new facts without coordinating deploys with every consumer.

4. **Schema registry benefits?**
   Compatibility is enforced at produce time instead of discovered as consumer failures in production.

5. **What about replaying old events after a change?**
   Keep consumers able to read all versions within retention, or use upcasters to convert old events on read.
