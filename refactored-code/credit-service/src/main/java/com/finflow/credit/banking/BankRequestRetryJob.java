package com.finflow.credit.banking;

import com.finflow.credit.common.Times;
import com.finflow.credit.config.CreditProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Saga timeout: commands still PENDING after {@code retry-after-minutes} are re-published with the same requestId.
 * After {@code max-publish-attempts} the request is left PENDING (never auto-failed: core-banking may still have
 * moved money) and reported as stuck for operations.
 */
@Component
public class BankRequestRetryJob {

    private static final Logger log = LoggerFactory.getLogger(BankRequestRetryJob.class);

    private final BankRequestRepository repository;
    private final BankingCommandService commands;
    private final TransactionTemplate transactionTemplate;
    private final CreditProperties properties;
    private final Clock clock;

    public BankRequestRetryJob(BankRequestRepository repository, BankingCommandService commands,
                               PlatformTransactionManager transactionManager, CreditProperties properties, Clock clock) {
        this.repository = repository;
        this.commands = commands;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${finflow.lending.banking.retry-poll-ms:60000}",
            initialDelayString = "${finflow.lending.banking.retry-poll-ms:60000}")
    public void republishStale() {
        int max = properties.banking().maxPublishAttempts();
        Instant before = Times.now(clock).minus(Duration.ofMinutes(properties.banking().retryAfterMinutes()));
        List<Long> stale = repository.findStale(BankRequest.Status.PENDING, before, max);
        for (Long id : stale) {
            transactionTemplate.executeWithoutResult(status -> repository.findByIdForUpdate(id)
                    .filter(r -> r.getStatus() == BankRequest.Status.PENDING)
                    .ifPresent(r -> {
                        commands.publish(r);
                        log.info("Re-published bank request {} type={} attempt={}", r.getRequestId(),
                                r.getCommandType(), r.getPublishCount());
                    }));
        }
        long stuck = repository.countByStatusAndPublishCountGreaterThanEqual(BankRequest.Status.PENDING, max);
        if (stuck > 0) {
            log.error("{} bank request(s) exhausted re-publish attempts and need operator attention", stuck);
        }
    }
}
