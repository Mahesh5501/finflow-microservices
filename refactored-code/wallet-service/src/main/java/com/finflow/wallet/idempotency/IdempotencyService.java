package com.finflow.wallet.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Blueprint idempotency for money POSTs.
 * <ul>
 *   <li>same (caller, key) + same request hash → replay stored status/body ({@code replayed=true})</li>
 *   <li>same (caller, key) + different hash → {@code 409 IDEMPOTENCY_KEY_REUSED}</li>
 *   <li>new key → key row inserted <b>first</b> in the business transaction, then the action runs and the
 *       response is stored in the same commit. A concurrent duplicate blocks on the unique index, then fails
 *       and is answered from the winner's stored response — the money moves exactly once.</li>
 * </ul>
 * Failed actions roll back the key row too, so a client may retry the same key after fixing the cause.
 */
@Service
public class IdempotencyService {

    public static final int MAX_KEY_LENGTH = 64;

    private final IdempotencyRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public IdempotencyService(
            IdempotencyRepository repository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ResponseEntity<?> execute(
            String caller,
            String idempotencyKey,
            String operation,
            Object request,
            Supplier<ResponseEntity<?>> action
    ) {
        String key = validateKey(idempotencyKey);
        String hash = hash(operation, request);

        var existing = repository.findByCallerAndIdempotencyKey(caller, key);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }

        try {
            return transactionTemplate.execute(status -> {
                IdempotencyRecord record = repository.saveAndFlush(new IdempotencyRecord(caller, key, hash, Money.now()));
                ResponseEntity<?> response = action.get();
                record.complete(response.getStatusCode().value(), toJson(response.getBody()));
                return response;
            });
        } catch (DataIntegrityViolationException duplicate) {
            IdempotencyRecord winner = repository.findByCallerAndIdempotencyKey(caller, key).orElseThrow(() -> duplicate);
            return replay(winner, hash);
        }
    }

    private ResponseEntity<?> replay(IdempotencyRecord record, String hash) {
        if (!record.getRequestHash().equals(hash)) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request");
        }
        if (!record.isCompleted()) {
            throw ApiException.conflict("IDEMPOTENCY_REQUEST_IN_PROGRESS",
                    "A request with this Idempotency-Key is still in progress");
        }
        JsonNode body = fromJson(record.getResponseBody());
        if (body instanceof ObjectNode object && object.has("replayed")) {
            object.put("replayed", true);
        }
        return ResponseEntity.status(record.getResponseStatus()).body(body);
    }

    public static String validateKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }
        String key = idempotencyKey.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_INVALID", "Idempotency-Key must be at most 64 characters");
        }
        return key;
    }

    private String hash(String operation, Object request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(operation.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
            digest.update(objectMapper.writeValueAsBytes(request));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("Cannot hash idempotent request", ex);
        }
    }

    private String toJson(Object body) {
        try {
            return body == null ? null : objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot store idempotent response", ex);
        }
    }

    private JsonNode fromJson(String body) {
        try {
            return body == null ? null : objectMapper.readTree(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Stored idempotent response is corrupt", ex);
        }
    }
}
