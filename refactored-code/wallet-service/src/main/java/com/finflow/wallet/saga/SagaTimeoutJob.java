package com.finflow.wallet.saga;

import com.finflow.wallet.common.Money;
import com.finflow.wallet.security.WalletProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Re-publishes saga commands for sagas PENDING longer than {@code wallet.saga.timeout-minutes} (default 5). */
@Component
@ConditionalOnProperty(name = "wallet.saga.timeout-job-enabled", havingValue = "true")
public class SagaTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(SagaTimeoutJob.class);

    private final BankTransferSagaRepository sagaRepository;
    private final BankSagaService sagaService;
    private final Duration timeout;

    public SagaTimeoutJob(BankTransferSagaRepository sagaRepository, BankSagaService sagaService, WalletProperties properties) {
        this.sagaRepository = sagaRepository;
        this.sagaService = sagaService;
        this.timeout = Duration.ofMinutes(properties.getSaga().getTimeoutMinutes());
    }

    @Scheduled(fixedDelayString = "${wallet.saga.timeout-check-ms:60000}")
    public void republishStale() {
        Instant staleBefore = Money.now().minus(timeout);
        for (String sagaId : sagaRepository.findStalePendingIds(staleBefore, PageRequest.of(0, 100))) {
            try {
                sagaService.republishIfStale(sagaId, staleBefore);
            } catch (RuntimeException ex) {
                log.warn("Saga {} re-publish failed: {}", sagaId, ex.getClass().getSimpleName());
            }
        }
    }
}
