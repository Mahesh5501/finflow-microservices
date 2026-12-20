package com.finflow.banking.transaction.application;

import java.util.Locale;
import java.util.UUID;

/** Human-friendly journal references, e.g. {@code DEP-3F9A1C2B7D4E4F0A9B21}. */
public final class References {

    private References() {
    }

    public static String next(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
    }
}
