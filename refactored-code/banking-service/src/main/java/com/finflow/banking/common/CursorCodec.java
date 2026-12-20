package com.finflow.banking.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;

/** Opaque cursor = Base64URL("&lt;createdAt epochMillis&gt;:&lt;id&gt;"), ordered by (created_at DESC, id DESC). */
public final class CursorCodec {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;
    /** Upper bound used for the first page so a single keyset query serves every page. */
    public static final Instant FIRST_PAGE_INSTANT = Instant.parse("9999-12-31T00:00:00Z");

    private CursorCodec() {
    }

    public record Position(Instant createdAt, long id) {
    }

    public static String encode(Instant createdAt, long id) {
        String raw = createdAt.toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Position decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return new Position(FIRST_PAGE_INSTANT, Long.MAX_VALUE);
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int sep = raw.indexOf(':');
            if (sep <= 0) {
                throw new IllegalArgumentException("separator missing");
            }
            return new Position(Instant.ofEpochMilli(Long.parseLong(raw.substring(0, sep))),
                    Long.parseLong(raw.substring(sep + 1)));
        } catch (IllegalArgumentException ex) {
            throw BankingException.badRequest("INVALID_CURSOR", "Cursor is malformed");
        }
    }

    public static int limit(Integer requested) {
        if (requested == null) {
            return DEFAULT_LIMIT;
        }
        if (requested < 1 || requested > MAX_LIMIT) {
            throw BankingException.badRequest("INVALID_LIMIT", "limit must be between 1 and " + MAX_LIMIT);
        }
        return requested;
    }

    /** Builds a page from a query that fetched {@code limit + 1} rows. */
    public static <E, T> CursorPage<T> page(List<E> rows, int limit, Function<E, Instant> createdAt,
                                            Function<E, Long> id, Function<E, T> mapper) {
        boolean hasMore = rows.size() > limit;
        List<E> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String next = null;
        if (hasMore) {
            E last = pageRows.get(pageRows.size() - 1);
            next = encode(createdAt.apply(last), id.apply(last));
        }
        return new CursorPage<>(pageRows.stream().map(mapper).toList(), next, hasMore);
    }
}
