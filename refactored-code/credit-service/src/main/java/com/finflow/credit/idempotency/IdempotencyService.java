package com.finflow.credit.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.Times;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Idempotency-Key handling for money-moving POSTs. The key row is inserted in the same transaction as the business
 * change, so either both commit or neither does. Same key + same body replays the stored response; same key with a
 * different body is rejected with 409 IDEMPOTENCY_KEY_REUSED.
 */
@Service
public class IdempotencyService {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAY_HEADER = "Idempotency-Replayed";
    private static final int MAX_KEY_LENGTH = 64;

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public IdempotencyService(IdempotencyRecordRepository repository, ObjectMapper objectMapper,
                              PlatformTransactionManager transactionManager, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public ResponseEntity<Object> execute(String caller, String key, String scope, Object request,
                                          HttpStatus successStatus, Supplier<?> action) {
        validateKey(key);
        String hash = hash(scope, request);
        Optional<IdempotencyRecord> existing = repository.findByCallerAndIdempotencyKey(caller, key);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        try {
            return transactionTemplate.execute(status -> {
                IdempotencyRecord record = repository.saveAndFlush(
                        new IdempotencyRecord(caller, key, hash, Times.now(clock)));
                Object body = action.get();
                record.complete(successStatus.value(), toJson(body));
                repository.save(record);
                return ResponseEntity.status(successStatus).header(REPLAY_HEADER, "false").body(body);
            });
        } catch (DataIntegrityViolationException duplicate) {
            return repository.findByCallerAndIdempotencyKey(caller, key)
                    .map(record -> replay(record, hash))
                    .orElseThrow(() -> duplicate);
        }
    }

    private ResponseEntity<Object> replay(IdempotencyRecord record, String hash) {
        if (!record.getRequestHash().equals(hash)) {
            throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request");
        }
        if (record.getResponseStatus() == null) {
            throw ApiException.conflict("IDEMPOTENCY_REQUEST_IN_PROGRESS",
                    "A request with this Idempotency-Key is still being processed");
        }
        try {
            JsonNode body = record.getResponseBody() == null ? null : objectMapper.readTree(record.getResponseBody());
            return ResponseEntity.status(record.getResponseStatus()).header(REPLAY_HEADER, "true").body(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Stored idempotent response is not valid JSON", ex);
        }
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw ApiException.badRequest("IDEMPOTENCY_KEY_INVALID", "Idempotency-Key must be at most 64 characters");
        }
    }

    private String hash(String scope, Object request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = (scope + "\n" + toJson(request)).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize idempotent payload", ex);
        }
    }
}
