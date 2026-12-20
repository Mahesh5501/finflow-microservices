package com.finflow.wallet.ledger;

import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.Wallet;
import com.finflow.wallet.wallet.persistence.WalletRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves system account ids per currency. Flyway seeds INR/USD/EUR/GBP; any other currency
 * (or H2 slice tests without Flyway) is created lazily in its own transaction so a unique-key race
 * never poisons the caller's money transaction.
 */
@Component
public class SystemAccountProvisioner {

    private final WalletRepository walletRepository;
    private final TransactionTemplate requiresNew;
    private final Map<String, Long> cache = new ConcurrentHashMap<>();

    public SystemAccountProvisioner(WalletRepository walletRepository, PlatformTransactionManager transactionManager) {
        this.walletRepository = walletRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Long accountId(SystemAccount code, String currency) {
        String key = code.name() + ":" + currency;
        Long cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Long id = walletRepository.findBySystemCodeAndCurrency(code, currency)
                .map(Wallet::getId)
                .orElseGet(() -> create(code, currency));
        cache.put(key, id);
        return id;
    }

    private Long create(SystemAccount code, String currency) {
        try {
            return requiresNew.execute(status -> walletRepository.saveAndFlush(Wallet.system(code, currency)).getId());
        } catch (DataIntegrityViolationException raced) {
            return requiresNew.execute(status -> walletRepository.findBySystemCodeAndCurrency(code, currency)
                    .orElseThrow(() -> raced)
                    .getId());
        }
    }

    /** Test hook: H2 create-drop contexts are recreated between Spring contexts. */
    public void clearCache() {
        cache.clear();
    }
}
