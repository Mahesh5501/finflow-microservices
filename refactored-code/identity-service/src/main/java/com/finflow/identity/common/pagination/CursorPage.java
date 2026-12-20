package com.finflow.identity.common.pagination;

import java.time.Instant;
import java.util.List;
import java.util.function.Function;

/** Blueprint list response: {@code { items, nextCursor, hasMore }}. */
public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {

    /**
     * Builds a page from {@code limit + 1} fetched rows: the extra row only signals {@code hasMore}.
     */
    public static <E, T> CursorPage<T> of(
            List<E> rows,
            int limit,
            Function<E, Instant> createdAt,
            Function<E, Long> id,
            Function<E, T> mapper
    ) {
        boolean hasMore = rows.size() > limit;
        List<E> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = null;
        if (hasMore) {
            E last = pageRows.getLast();
            nextCursor = CursorCodec.encode(createdAt.apply(last), id.apply(last));
        }
        return new CursorPage<>(pageRows.stream().map(mapper).toList(), nextCursor, hasMore);
    }
}
