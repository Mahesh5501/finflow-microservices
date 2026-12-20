package com.finflow.identity.common.pagination;

import com.finflow.identity.exception.ApiException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Opaque cursor = Base64URL of {@code "<createdAt epochMillis>:<id>"}; lists are ordered by
 * {@code (created_at DESC, id DESC)}. Entities paged this way store {@code created_at} truncated
 * to milliseconds so the cursor comparison is exact.
 */
public final class CursorCodec {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    private CursorCodec() {
    }

    public record Cursor(Instant createdAt, long id) {
    }

    public static String encode(Instant createdAt, long id) {
        String raw = createdAt.toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** @return decoded cursor, or {@code null} when no cursor was supplied */
    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = raw.indexOf(':');
            if (separator <= 0) {
                throw new IllegalArgumentException("missing separator");
            }
            long millis = Long.parseLong(raw.substring(0, separator));
            long id = Long.parseLong(raw.substring(separator + 1));
            return new Cursor(Instant.ofEpochMilli(millis), id);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "Cursor is malformed");
        }
    }

    public static int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiException.badRequest("INVALID_LIMIT", "limit must be between 1 and " + MAX_LIMIT);
        }
        return limit;
    }
}
