# 19 — Cursor vs Offset Pagination

## Why it matters

Transaction histories grow without bound and change constantly. A customer scrolling their ledger while new
postings arrive must not see duplicates or miss rows, and page 500 must be as fast as page 1.

## Problem

`LIMIT 20 OFFSET 10000`:

- The DB still reads and discards 10,000 rows → latency grows linearly with depth.
- A new posting inserted at the top shifts every page → the client sees a row twice or skips one.
- `COUNT(*)` for "total pages" on a large table is expensive.

## Alternatives

| Option | Description |
|---|---|
| Offset/limit | `page=n&size=20` |
| Keyset (cursor) | `WHERE (created_at, id) < (:ts, :id) ORDER BY created_at DESC, id DESC LIMIT n` |
| Opaque cursor | Keyset values encoded in a token the client can't interpret |
| Seek by id only | `WHERE id < :lastId` |
| Snapshot/point-in-time | Paginate a frozen snapshot (search engines) |

## Trade-offs

| Option | Deep-page speed | Stability under inserts | Random page jump | Total count |
|---|---|---|---|---|
| Offset | Slow | Unstable | Yes | Easy |
| Keyset/cursor | Constant (index seek) | Stable | No | Separate query |
| Id-only seek | Fast | Stable | No | — |
| Snapshot | Fast | Stable | Limited | Yes |

Keyset requires: a **deterministic total order** (add a unique tie-breaker like `id`), a matching composite index,
and no arbitrary sort columns per request.

## How FinFlow implements it

Contract (blueprint §4):

- Request: `?limit=20&cursor=<opaque>` (limit clamped 1–100, default 20).
- Response: `{ "items": [...], "nextCursor": "...|null", "hasMore": bool }`.
- Cursor = Base64URL of `"<createdAt epochMillis>:<id>"`, order `(created_at DESC, id DESC)`.

```sql
SELECT * FROM ledger_postings
WHERE account_id = :accountId
  AND (created_at < :ts OR (created_at = :ts AND id < :id))
ORDER BY created_at DESC, id DESC
LIMIT :limitPlusOne;
```

- `CursorCodec.encode(createdAt, id)` / `decode(String)` — duplicated per service; invalid cursor → 400
  `INVALID_CURSOR`.
- Fetch `limit + 1` rows: if the extra row exists, `hasMore=true` and `nextCursor` encodes the last returned row.
- Indexes: `ledger_postings (account_id, created_at, id)`, `wallet_postings (account_id, created_at, id)`
  (`ix_wallet_postings_account_created`), `bank_transfer_sagas (wallet_id, created_at)`, notifications by
  `(user_id, created_at, id)`.
- The owner filter (`account_id`, `user_id`) is always part of the WHERE clause, so a forged cursor can't reach
  another customer's data — the cursor only encodes position, never identity.
- Admin screens that truly need page numbers (small reference tables) may still use offset.

Algorithm diagram: [LLD §1.4](../architecture/LLD.md#14-cursor-pagination-algorithm).

## Interview questions

1. **Why is offset pagination slow on deep pages?**
   The database must walk and discard all skipped rows; cost is O(offset + limit).

2. **Why include `id` in the cursor?**
   `created_at` isn't unique; without a tie-breaker, rows with the same timestamp can be skipped or repeated.

3. **Why make the cursor opaque?**
   It lets you change the internal format (add fields, change sort) without breaking clients and discourages
   clients from constructing cursors.

4. **How do you support "previous page"?**
   Return a `prevCursor` from the first row and query with reversed comparison and order, then reverse the result.

5. **Is a cursor a security risk?**
   Only if it carries authorization. FinFlow's cursor is just position; ownership is enforced by the query filter.
