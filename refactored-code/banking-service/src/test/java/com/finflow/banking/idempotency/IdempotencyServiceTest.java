package com.finflow.banking.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.finflow.banking.common.BankingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IdempotencyServiceTest {

    record TransferCommand(String from, String to, BigDecimal amount) {
    }

    record TransferResult(String transactionId, BigDecimal amount) {
    }

    private IdempotencyRepository repository;
    private PlatformTransactionManager txManager;
    private IdempotencyService service;
    private final AtomicInteger executions = new AtomicInteger();

    @BeforeEach
    void setUp() {
        repository = mock(IdempotencyRepository.class);
        txManager = mock(PlatformTransactionManager.class);
        TransactionStatus status = new SimpleTransactionStatus();
        when(txManager.getTransaction(any())).thenReturn(status);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        service = new IdempotencyService(repository, new TransactionTemplate(txManager), mapper,
                Clock.fixed(Instant.parse("2026-12-18T06:00:00Z"), ZoneOffset.UTC));
        when(repository.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private TransferResult work() {
        executions.incrementAndGet();
        return new TransferResult("txn-1", new BigDecimal("100.0000"));
    }

    @Test
    void firstRequestExecutesAndStoresResponse() {
        TransferCommand command = new TransferCommand("A", "B", new BigDecimal("100"));
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1")).thenReturn(Optional.empty());

        IdempotentResult<TransferResult> result = service.execute("user:1", "k1", "TRANSFER", command,
                TransferResult.class, 201, this::work);

        assertThat(result.replayed()).isFalse();
        assertThat(result.status()).isEqualTo(201);
        assertThat(result.body().transactionId()).isEqualTo("txn-1");
        assertThat(executions.get()).isEqualTo(1);
        verify(repository).saveAndFlush(any(IdempotencyRecord.class));
        verify(txManager).commit(any());
    }

    @Test
    void sameKeyAndSameBodyReplaysStoredResponse() {
        TransferCommand command = new TransferCommand("A", "B", new BigDecimal("100"));
        IdempotencyRecord stored = new IdempotencyRecord("k1", "user:1", "TRANSFER", service.hash("TRANSFER", command),
                201, "{\"transactionId\":\"txn-1\",\"amount\":100.0000}", Instant.now());
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1")).thenReturn(Optional.of(stored));

        IdempotentResult<TransferResult> result = service.execute("user:1", "k1", "TRANSFER", command,
                TransferResult.class, 201, this::work);

        assertThat(result.replayed()).isTrue();
        assertThat(result.body().transactionId()).isEqualTo("txn-1");
        assertThat(executions.get()).isZero();
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void sameKeyWithDifferentBodyIsConflict() {
        TransferCommand original = new TransferCommand("A", "B", new BigDecimal("100"));
        IdempotencyRecord stored = new IdempotencyRecord("k1", "user:1", "TRANSFER", service.hash("TRANSFER", original),
                201, "{}", Instant.now());
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1")).thenReturn(Optional.of(stored));

        TransferCommand changed = new TransferCommand("A", "B", new BigDecimal("101"));
        assertThatThrownBy(() -> service.execute("user:1", "k1", "TRANSFER", changed, TransferResult.class, 201,
                this::work))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(executions.get()).isZero();
    }

    @Test
    void sameKeyForDifferentOperationIsConflict() {
        TransferCommand command = new TransferCommand("A", "B", new BigDecimal("100"));
        IdempotencyRecord stored = new IdempotencyRecord("k1", "user:1", "WITHDRAWAL",
                service.hash("WITHDRAWAL", command), 201, "{}", Instant.now());
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1")).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.execute("user:1", "k1", "TRANSFER", command, TransferResult.class, 201,
                this::work))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void concurrentDuplicateLosingUniqueIndexReplaysWinner() {
        TransferCommand command = new TransferCommand("A", "B", new BigDecimal("100"));
        IdempotencyRecord winner = new IdempotencyRecord("k1", "user:1", "TRANSFER", service.hash("TRANSFER", command),
                201, "{\"transactionId\":\"txn-winner\",\"amount\":100}", Instant.now());
        ReflectionTestUtils.setField(winner, "id", 7L);
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(repository.saveAndFlush(any(IdempotencyRecord.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for uk_idempotency_caller_key"));

        IdempotentResult<TransferResult> result = service.execute("user:1", "k1", "TRANSFER", command,
                TransferResult.class, 201, this::work);

        assertThat(result.replayed()).isTrue();
        assertThat(result.body().transactionId()).isEqualTo("txn-winner");
        assertThat(executions.get()).isZero();
        verify(txManager).rollback(any());
    }

    @Test
    void businessFailureRollsBackSoKeyCanBeRetried() {
        TransferCommand command = new TransferCommand("A", "B", new BigDecimal("100"));
        when(repository.findByCallerAndIdempotencyKey("user:1", "k1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.execute("user:1", "k1", "TRANSFER", command, TransferResult.class, 201,
                () -> {
                    throw BankingException.unprocessable("INSUFFICIENT_FUNDS", "no money");
                }))
                .isInstanceOf(BankingException.class)
                .extracting("code").isEqualTo("INSUFFICIENT_FUNDS");
        verify(txManager).rollback(any());
        verify(txManager, never()).commit(any());
    }

    @Test
    void missingOrOversizedKeyIsRejected() {
        TransferCommand command = new TransferCommand("A", "B", BigDecimal.ONE);
        assertThatThrownBy(() -> service.execute("user:1", " ", "TRANSFER", command, TransferResult.class, 201, this::work))
                .extracting("code").isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThatThrownBy(() -> service.execute("user:1", "x".repeat(65), "TRANSFER", command, TransferResult.class,
                201, this::work))
                .extracting("code").isEqualTo("IDEMPOTENCY_KEY_INVALID");
    }
}
