package com.finflow.commerce.common;

import com.finflow.commerce.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Opaque keyset cursor: Base64URL of {@code "<createdAt epochMillis>:<id>"}, for {@code (created_at DESC, id DESC)}.
 */
public record Cursor(Instant createdAt, long id) {

    public String encode() {
        String raw = createdAt.toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String token) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int sep = raw.indexOf(':');
            if (sep <= 0) {
                throw new IllegalArgumentException("separator");
            }
            return new Cursor(Instant.ofEpochMilli(Long.parseLong(raw.substring(0, sep))),
                    Long.parseLong(raw.substring(sep + 1)));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "Cursor is malformed");
        }
    }
}
