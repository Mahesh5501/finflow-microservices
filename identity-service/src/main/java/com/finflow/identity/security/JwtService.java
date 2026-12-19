package com.finflow.identity.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Issues and verifies RS256 access tokens.
 *
 * <p>Claims: {@code sub} (userId), {@code email}, {@code roles}, {@code permissions}, {@code orgIds},
 * {@code customerStatus} (customers only), {@code iss=finflow-identity}, {@code jti}, {@code iat}, {@code exp}.
 */
@Service
public class JwtService {

    public static final String DEFAULT_ISSUER = "finflow-identity";

    private final RSAPrivateKey privateKey;
    private final RSAPublicKey publicKey;
    private final String keyId;
    private final long accessExpirationMs;
    private final String issuer;

    @Autowired
    public JwtService(
            @Value("${jwt.access-expiration-ms}") long accessExpirationMs,
            @Value("${jwt.signing-key-path:.local/identity/signing-key.pk8}") String signingKeyPath,
            @Value("${jwt.generate-key-if-missing:true}") boolean generateKeyIfMissing,
            @Value("${jwt.issuer:" + DEFAULT_ISSUER + "}") String issuer) {
        if (accessExpirationMs <= 0) {
            throw new IllegalArgumentException("jwt.access-expiration-ms must be greater than zero");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException("jwt.issuer must not be blank");
        }

        try {
            KeyPair pair = SigningKeyStore.load(Path.of(signingKeyPath), generateKeyIfMissing);
            this.privateKey = (RSAPrivateKey) pair.getPrivate();
            this.publicKey = (RSAPublicKey) pair.getPublic();

            // Derive kid from the persisted public key so it remains stable across restarts.
            this.keyId = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded()));
            this.accessExpirationMs = accessExpirationMs;
            this.issuer = issuer;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize persistent JWT signing key", e);
        }
    }

    /** Convenience for tests and tools: default issuer. */
    public JwtService(long accessExpirationMs, String signingKeyPath, boolean generateKeyIfMissing) {
        this(accessExpirationMs, signingKeyPath, generateKeyIfMissing, DEFAULT_ISSUER);
    }

    public String createAccessToken(AccessTokenClaims claims) {
        if (claims == null) {
            throw new IllegalArgumentException("JWT claims must not be null");
        }
        if (claims.userId() == null || claims.userId() <= 0) {
            throw new IllegalArgumentException("JWT userId must be a positive value");
        }
        if (claims.email() == null || claims.email().isBlank()) {
            throw new IllegalArgumentException("JWT email must not be blank");
        }
        if (claims.roles() == null || claims.orgIds() == null || claims.permissions() == null) {
            throw new IllegalArgumentException("JWT roles, orgIds and permissions must not be null");
        }

        Instant now = Instant.now();
        var builder = Jwts.builder()
                .header()
                .keyId(keyId)
                .and()
                .issuer(issuer)
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(claims.userId()))
                .claim("email", claims.email())
                .claim("roles", List.copyOf(claims.roles()))
                .claim("permissions", List.copyOf(claims.permissions()))
                .claim("orgIds", List.copyOf(claims.orgIds()))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessExpirationMs)));
        if (claims.customerStatus() != null) {
            builder.claim("customerStatus", claims.customerStatus());
        }
        return builder.signWith(privateKey, Jwts.SIG.RS256).compact();
    }

    /** Verifies signature, expiry and issuer. */
    public Claims parse(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("JWT must not be blank");
        }

        return Jwts.parser()
                .verifyWith(publicKey)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public List<String> permissions(Claims claims) {
        return stringList(claims, "permissions", true);
    }

    public List<String> roles(Claims claims) {
        return stringList(claims, "roles", false);
    }

    public List<Long> orgIds(Claims claims) {
        Object raw = claims.get("orgIds");
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof Collection<?> collection)) {
            throw new IllegalArgumentException("JWT orgIds claim is invalid");
        }
        return collection.stream()
                .map(value -> {
                    if (!(value instanceof Number number)) {
                        throw new IllegalArgumentException("JWT contains an invalid org id");
                    }
                    return number.longValue();
                })
                .toList();
    }

    public long getAccessExpirationSeconds() {
        return accessExpirationMs / 1000;
    }

    public String getIssuer() {
        return issuer;
    }

    /**
     * RFC 7517 JWKS — other FinFlow services use this public key to verify access tokens.
     */
    public Map<String, Object> jwks() {
        Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put("kty", "RSA");
        jwk.put("kid", keyId);
        jwk.put("use", "sig");
        jwk.put("alg", "RS256");
        jwk.put("n", base64Url(publicKey.getModulus()));
        jwk.put("e", base64Url(publicKey.getPublicExponent()));
        return Map.of("keys", List.of(jwk));
    }

    private static List<String> stringList(Claims claims, String name, boolean required) {
        Object raw = claims.get(name);
        if (raw == null && !required) {
            return List.of();
        }
        if (!(raw instanceof Collection<?> collection)) {
            throw new IllegalArgumentException("JWT " + name + " claim is missing or invalid");
        }
        return collection.stream()
                .map(value -> {
                    if (!(value instanceof String text) || text.isBlank()) {
                        throw new IllegalArgumentException("JWT contains an invalid " + name + " entry");
                    }
                    return text;
                })
                .toList();
    }

    private static String base64Url(BigInteger value) {
        byte[] bytes = value.toByteArray();

        // BigInteger may add a leading zero sign byte.
        if (bytes.length > 1 && bytes[0] == 0) {
            byte[] trimmed = new byte[bytes.length - 1];
            System.arraycopy(bytes, 1, trimmed, 0, trimmed.length);
            bytes = trimmed;
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
