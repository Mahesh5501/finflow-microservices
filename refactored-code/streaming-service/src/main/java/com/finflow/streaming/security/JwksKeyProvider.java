package com.finflow.streaming.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class JwksKeyProvider {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String jwksUrl;
    private final long cacheTtlSeconds;
    private final Map<String, RSAPublicKey> keysByKid = new ConcurrentHashMap<>();
    private volatile Instant cacheExpiresAt = Instant.EPOCH;

    public JwksKeyProvider(ObjectMapper objectMapper,
                           @Value("${identity.jwks-url:http://localhost:18081/.well-known/jwks.json}") String jwksUrl,
                           @Value("${identity.jwks-cache-seconds:300}") long cacheTtlSeconds) {
        this.objectMapper = objectMapper;
        this.jwksUrl = jwksUrl;
        this.cacheTtlSeconds = cacheTtlSeconds;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(3).toMillis());
        factory.setReadTimeout((int) Duration.ofSeconds(5).toMillis());
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public RSAPublicKey getKey(String kid) {
        if (kid == null || kid.isBlank()) {
            throw new IllegalStateException("JWT header has no kid");
        }
        if (Instant.now().isAfter(cacheExpiresAt) || !keysByKid.containsKey(kid)) {
            refresh();
        }
        RSAPublicKey key = keysByKid.get(kid);
        if (key == null) {
            throw new IllegalStateException("No JWKS key for kid");
        }
        return key;
    }

    private synchronized void refresh() {
        try {
            String body = restClient.get().uri(jwksUrl).retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(body);
            Map<String, RSAPublicKey> next = new ConcurrentHashMap<>();
            for (JsonNode jwk : root.path("keys")) {
                String kid = jwk.path("kid").asText(null);
                if (kid == null || !"RSA".equals(jwk.path("kty").asText())) {
                    continue;
                }
                next.put(kid, rsa(jwk.path("n").asText(), jwk.path("e").asText()));
            }
            keysByKid.clear();
            keysByKid.putAll(next);
            cacheExpiresAt = Instant.now().plusSeconds(cacheTtlSeconds);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to load JWKS", ex);
        }
    }

    private static RSAPublicKey rsa(String n, String e) throws Exception {
        RSAPublicKeySpec spec = new RSAPublicKeySpec(
                new BigInteger(1, Base64.getUrlDecoder().decode(n)),
                new BigInteger(1, Base64.getUrlDecoder().decode(e)));
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
    }
}
