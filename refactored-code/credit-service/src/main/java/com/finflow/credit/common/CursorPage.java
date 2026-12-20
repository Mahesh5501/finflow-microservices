package com.finflow.credit.common;

import java.time.Instant;
import java.util.List;
import java.util.function.Function;

/** Cursor-paginated list response: {@code { items, nextCursor, hasMore }}. */
public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    public static int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiException.badRequest("INVALID_LIMIT", "limit must be between 1 and " + MAX_LIMIT);
        }
        return limit;
    }

    /**
     * Builds a page from rows fetched with {@code limit + 1}; the extra row only signals {@code hasMore}.
     */
    public static <E, T> CursorPage<T> of(List<E> fetched, int limit, Function<E, T> mapper,
                                          Function<E, Instant> createdAt, Function<E, Long> id) {
        boolean hasMore = fetched.size() > limit;
        List<E> page = hasMore ? fetched.subList(0, limit) : fetched;
        String next = null;
        if (hasMore) {
            E last = page.get(page.size() - 1);
            next = new CursorKey(createdAt.apply(last), id.apply(last)).encode();
        }
        return new CursorPage<>(page.stream().map(mapper).toList(), next, hasMore);
    }
}
