package com.finflow.identity.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Keyed hash (HMAC-SHA256 with a server-side pepper) for low-entropy identifiers such as tax ids
 * and KYC document numbers. A plain SHA-256 of a PAN/Aadhaar could be brute-forced; the pepper
 * ({@code IDENTITY_HASH_PEPPER}) prevents offline guessing from a DB dump alone.
 */
@Component
public class SensitiveDataHasher {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public SensitiveDataHasher(@Value("${identity.security.hash-pepper}") String pepper) {
        if (pepper == null || pepper.length() < 16) {
            throw new IllegalStateException("identity.security.hash-pepper must be at least 16 characters");
        }
        this.key = new SecretKeySpec(pepper.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /** Upper-cases and strips spaces/hyphens so "abcde 1234f" and "ABCDE1234F" hash the same. */
    public static String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    public String hash(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(normalize(value).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 not available", e);
        }
    }

    public static String last4(String value) {
        String normalized = normalize(value);
        return normalized.length() <= 4 ? normalized : normalized.substring(normalized.length() - 4);
    }
}
