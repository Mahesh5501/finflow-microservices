package com.finflow.credit.common;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/** Opaque cursor = Base64URL("&lt;createdAt epochMillis&gt;:&lt;id&gt;"), ordering (created_at DESC, id DESC). */
public record CursorKey(Instant createdAt, long id) {

    public static final CursorKey START = new CursorKey(Instant.parse("9000-01-01T00:00:00Z"), Long.MAX_VALUE);

    public String encode() {
        String raw = createdAt.toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static CursorKey decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return START;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int sep = raw.indexOf(':');
            if (sep <= 0) {
                throw new IllegalArgumentException("separator");
            }
            return new CursorKey(Instant.ofEpochMilli(Long.parseLong(raw.substring(0, sep))),
                    Long.parseLong(raw.substring(sep + 1)));
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "cursor is malformed");
        }
    }

    public static Pageable fetch(int limit) {
        return PageRequest.of(0, limit + 1);
    }
}
