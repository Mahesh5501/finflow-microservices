package com.finflow.banking.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.banking.common.BankingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Executes a money-moving operation at most once per (caller, Idempotency-Key).
 * <ol>
 *   <li>Existing completed key: same request hash replays the stored response, different hash -> 409.</li>
 *   <li>Otherwise, in ONE transaction: insert the key row (unique (caller,key) blocks a concurrent duplicate),
 *       run the operation, store the response. A business failure rolls everything back so the key can be retried.</li>
 *   <li>A concurrent duplicate loses on the unique index (DataIntegrityViolation) and replays the winner's response.</li>
 * </ol>
 */
@Service
public class IdempotencyService {

    public static final int MAX_KEY_LENGTH = 64;
    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private final IdempotencyRepository repository;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IdempotencyService(IdempotencyRepository repository, TransactionTemplate transactionTemplate,
                              ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public <T> IdempotentResult<T> execute(String caller, String key, String operation, Object request,
                                           Class<T> responseType, int successStatus, Supplier<T> action) {
        validateKey(key);
        String requestHash = hash(operation, request);

        Optional<IdempotencyRecord> existing = repository.findByCallerAndIdempotencyKey(caller, key);
        if (existing.isPresent()) {
            return replay(existing.get(), requestHash, responseType);
        }
        try {
            T body = transactionTemplate.execute(status -> {
                IdempotencyRecord record = repository.saveAndFlush(new IdempotencyRecord(key, caller, operation,
                        requestHash, 0, "", clock.instant().truncatedTo(ChronoUnit.MILLIS)));
                T result = action.get();
                record.complete(successStatus, toJson(result));
                return result;
            });
            return new IdempotentResult<>(successStatus, body, false);
        } catch (DataIntegrityViolationException ex) {
            Optional<IdempotencyRecord> winner = repository.findByCallerAndIdempotencyKey(caller, key);
            if (winner.isPresent()) {
                log.info("Idempotency race resolved by replay operation={}", operation);
                return replay(winner.get(), requestHash, responseType);
            }
            throw ex;
        }
    }

    private <T> IdempotentResult<T> replay(IdempotencyRecord record, String requestHash, Class<T> responseType) {
        if (!record.getRequestHash().equals(requestHash)) {
            throw BankingException.conflict("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request");
        }
        if (!record.isCompleted()) {
            throw BankingException.conflict("IDEMPOTENCY_IN_PROGRESS", "A request with this Idempotency-Key is in progress");
        }
        try {
            return new IdempotentResult<>(record.getResponseStatus(),
                    objectMapper.readValue(record.getResponseBody(), responseType), true);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Stored idempotent response is unreadable", ex);
        }
    }

    static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw BankingException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw BankingException.badRequest("IDEMPOTENCY_KEY_INVALID",
                    "Idempotency-Key must be at most " + MAX_KEY_LENGTH + " characters");
        }
    }

    String hash(String operation, Object request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(operation.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(objectMapper.writeValueAsBytes(request));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("Unable to hash request", ex);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize response", ex);
        }
    }
}
