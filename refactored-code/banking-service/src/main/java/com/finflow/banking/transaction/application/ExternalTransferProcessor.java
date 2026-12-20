package com.finflow.banking.transaction.application;

import com.finflow.banking.audit.AuditService;
import com.finflow.banking.config.BankingProperties;
import com.finflow.banking.ledger.application.FundsCheck;
import com.finflow.banking.ledger.application.GlAccounts;
import com.finflow.banking.ledger.application.GlCode;
import com.finflow.banking.ledger.application.JournalRequest;
import com.finflow.banking.ledger.application.LedgerService;
import com.finflow.banking.ledger.application.PostingInstruction;
import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.transaction.domain.ExternalTransfer;
import com.finflow.banking.transaction.domain.ExternalTransferStatus;
import com.finflow.banking.transaction.persistence.ExternalTransferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Drives PENDING external transfers through the simulated rail. Each transfer is processed in its own transaction
 * under a row lock, so concurrent scheduler instances never settle/fail the same transfer twice.
 * <ul>
 *   <li>SETTLED: debit EXTERNAL_CLEARING / credit a cash-vault shard chosen from the transfer id.</li>
 *   <li>FAILED: the original journal is reversed (customer re-credited from EXTERNAL_CLEARING).</li>
 * </ul>
 */
@Component
public class ExternalTransferProcessor {

    private static final Logger log = LoggerFactory.getLogger(ExternalTransferProcessor.class);
    private static final String SYSTEM_ACTOR = "system:external-rail";
    private static final int BATCH = 50;

    private final ExternalTransferRepository transfers;
    private final SimulatedRail rail;
    private final LedgerService ledger;
    private final GlAccounts glAccounts;
    private final AuditService audit;
    private final TransactionTemplate transactionTemplate;
    private final BankingProperties properties;
    private final Clock clock;

    public ExternalTransferProcessor(ExternalTransferRepository transfers, SimulatedRail rail, LedgerService ledger,
                                     GlAccounts glAccounts, AuditService audit,
                                     TransactionTemplate transactionTemplate, BankingProperties properties,
                                     Clock clock) {
        this.transfers = transfers;
        this.rail = rail;
        this.ledger = ledger;
        this.glAccounts = glAccounts;
        this.audit = audit;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${finflow.banking.external.poll-ms:5000}",
            initialDelayString = "${finflow.banking.external.poll-ms:5000}")
    public void processDue() {
        if (!properties.external().schedulerEnabled()) {
            return;
        }
        List<String> due = transfers.findDueIds(ExternalTransferStatus.PENDING, clock.instant(), PageRequest.of(0, BATCH));
        for (String id : due) {
            try {
                processOne(id);
            } catch (Exception ex) {
                log.warn("External transfer processing failed id={} error={}", id, ex.getClass().getSimpleName());
            }
        }
    }

    /** @return the resulting status, or null when the transfer was not pending. */
    public ExternalTransferStatus processOne(String transferId) {
        return transactionTemplate.execute(status -> {
            ExternalTransfer transfer = transfers.lockById(transferId).orElse(null);
            if (transfer == null || transfer.getStatus() != ExternalTransferStatus.PENDING) {
                return null;
            }
            SimulatedRail.Outcome outcome = rail.submit(transfer);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            if (outcome.settled()) {
                JournalEntry settlement = ledger.post(new JournalRequest(JournalType.EXTERNAL_TRANSFER_SETTLEMENT,
                        "SET-" + transfer.getId(), "External transfer settled (simulated rail)",
                        Channel.EXTERNAL_RAIL_SIMULATED, transfer.getCurrency(), null, SYSTEM_ACTOR, null, true,
                        List.of(PostingInstruction.debit(glAccounts.id(GlCode.EXTERNAL_CLEARING), transfer.getAmount()),
                                PostingInstruction.credit(glAccounts.cashVaultId(transfer.getId()), transfer.getAmount()))));
                transfer.settle(settlement.getId(), outcome.railReference(), now);
                audit.success(SYSTEM_ACTOR, "EXTERNAL_TRANSFER_SETTLE", "EXTERNAL_TRANSFER", transfer.getId(), null);
                log.info("External transfer settled id={}", transfer.getId());
            } else {
                JournalEntry reversal = ledger.reverse(transfer.getJournalId(),
                        "External transfer failed: " + outcome.failureReason(), SYSTEM_ACTOR, Channel.SYSTEM,
                        FundsCheck.NONE);
                transfer.fail(outcome.failureReason(), reversal.getId(), outcome.railReference(), now);
                audit.success(SYSTEM_ACTOR, "EXTERNAL_TRANSFER_FAIL", "EXTERNAL_TRANSFER", transfer.getId(),
                        "reason=" + outcome.failureReason());
                log.info("External transfer failed and reversed id={} reason={}", transfer.getId(),
                        outcome.failureReason());
            }
            return transfer.getStatus();
        });
    }
}
