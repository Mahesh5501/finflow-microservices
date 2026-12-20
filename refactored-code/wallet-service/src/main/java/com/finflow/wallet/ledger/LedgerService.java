package com.finflow.wallet.ledger;

import com.finflow.wallet.common.CorrelationId;
import com.finflow.wallet.common.Money;
import com.finflow.wallet.exception.ApiException;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.Wallet;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The only writer of balances. Every money movement is a balanced journal:
 * <ol>
 *   <li>validate Σdebit = Σcredit, amounts &gt; 0, single currency</li>
 *   <li>{@code SELECT ... FOR UPDATE} every touched account in ascending id order (deadlock-free)</li>
 *   <li>apply each leg to the locked account (status / non-negative checks live on {@link Wallet})</li>
 *   <li>append journal + immutable postings carrying {@code balance_after}</li>
 * </ol>
 * Must run inside the caller's transaction.
 */
@Service
public class LedgerService {

    private final EntityManager entityManager;
    private final JournalRepository journalRepository;
    private final PostingRepository postingRepository;
    private final SystemAccountProvisioner systemAccounts;

    public LedgerService(
            EntityManager entityManager,
            JournalRepository journalRepository,
            PostingRepository postingRepository,
            SystemAccountProvisioner systemAccounts
    ) {
        this.entityManager = entityManager;
        this.journalRepository = journalRepository;
        this.postingRepository = postingRepository;
        this.systemAccounts = systemAccounts;
    }

    public Long systemAccountId(SystemAccount code, String currency) {
        return systemAccounts.accountId(code, currency);
    }

    /**
     * Pessimistically locks the given accounts in ascending id order and returns fresh, locked instances.
     * Callers that need to validate (limits, ownership, status) before posting lock first, then post.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Wallet> lock(Collection<Long> accountIds) {
        Map<Long, Wallet> locked = new LinkedHashMap<>();
        // Flush first so a refresh in this same transaction reloads our own credits, not the pre-flush balance.
        entityManager.flush();
        for (Long id : new TreeSet<>(accountIds)) {
            Wallet wallet = entityManager.find(Wallet.class, id);
            if (wallet == null) {
                throw ApiException.notFound("WALLET_NOT_FOUND", "Wallet not found: " + id);
            }
            if (entityManager.getLockMode(wallet) != LockModeType.PESSIMISTIC_WRITE) {
                // refresh re-reads under the row lock, so the balance cannot be a stale pre-lock snapshot
                entityManager.refresh(wallet, LockModeType.PESSIMISTIC_WRITE);
            }
            locked.put(id, wallet);
        }
        return locked;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Wallet lock(Long accountId) {
        return lock(List.of(accountId)).get(accountId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PostedJournal post(JournalDraft draft) {
        draft.validate();
        List<JournalDraft.Leg> legs = draft.legs();
        Map<Long, Wallet> accounts = lock(legs.stream().map(JournalDraft.Leg::accountId).toList());
        for (Wallet account : accounts.values()) {
            if (!account.getCurrency().equals(draft.currency())) {
                throw ApiException.unprocessable("CURRENCY_MISMATCH",
                        "Account " + account.getId() + " currency " + account.getCurrency()
                                + " does not match journal currency " + draft.currency());
            }
        }

        Instant now = Money.now();
        JournalEntry journal = journalRepository.save(new JournalEntry(
                draft.type(),
                draft.reference(),
                draft.description(),
                draft.currency(),
                draft.totalDebits(),
                draft.initiatedBy(),
                CorrelationId.current(),
                now
        ));

        List<Posting> postings = new ArrayList<>(legs.size());
        Map<Long, BigDecimal> balances = new LinkedHashMap<>();
        for (JournalDraft.Leg leg : legs) {
            Wallet account = accounts.get(leg.accountId());
            BigDecimal after = account.applyPosting(leg.direction(), leg.amount());
            balances.put(account.getId(), after);
            postings.add(new Posting(journal, account.getId(), leg.direction(), leg.amount(), after, draft.currency(), now));
        }
        postingRepository.saveAll(postings);
        return new PostedJournal(journal, postings, balances);
    }
}
