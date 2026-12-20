package com.finflow.notification.common;

import com.finflow.notification.exception.ApiException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Opaque cursor = Base64URL("&lt;createdAt epochMillis&gt;:&lt;id&gt;"), ordered by (created_at DESC, id DESC).
 */
public final class CursorCodec {

    private CursorCodec() {
    }

    public record Cursor(Instant createdAt, long id) {
    }

    public static String encode(Instant createdAt, long id) {
        String raw = createdAt.toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int sep = raw.indexOf(':');
            if (sep <= 0) {
                throw new IllegalArgumentException("separator");
            }
            long millis = Long.parseLong(raw.substring(0, sep));
            long id = Long.parseLong(raw.substring(sep + 1));
            return new Cursor(Instant.ofEpochMilli(millis), id);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "Cursor is malformed");
        }
    }
}
