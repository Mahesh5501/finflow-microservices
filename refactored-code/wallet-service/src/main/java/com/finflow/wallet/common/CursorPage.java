package com.finflow.wallet.common;

import java.util.List;

/** Blueprint list envelope: {@code { items, nextCursor, hasMore }}. */
public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {
}
