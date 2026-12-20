package com.finflow.commerce.common;

import java.util.List;

/**
 * Blueprint list response: {@code { "items": [...], "nextCursor": "...|null", "hasMore": bool }}.
 */
public record CursorPage<T>(List<T> items, String nextCursor, boolean hasMore) {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    public static int clampLimit(Integer requested) {
        if (requested == null || requested <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(requested, MAX_LIMIT);
    }
}
