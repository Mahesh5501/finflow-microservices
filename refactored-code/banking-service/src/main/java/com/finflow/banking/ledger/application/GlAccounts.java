package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.persistence.AccountRepository;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves GL account ids by code. Ids never change once seeded, so they are cached.
 * Cash movements use one of {@value #CASH_VAULT_SHARDS} vault shards so deposits and withdrawals
 * do not all lock the single CASH_VAULT row.
 */
@Component
public class GlAccounts {

    public static final int CASH_VAULT_SHARDS = 16;

    private final AccountRepository accounts;
    private final Map<GlCode, Long> ids = new ConcurrentHashMap<>();
    private final Map<String, Long> shardIds = new ConcurrentHashMap<>();

    public GlAccounts(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Long id(GlCode code) {
        return ids.computeIfAbsent(code, c -> accounts.findByGlCode(c.name())
                .map(Account::getId)
                .orElseThrow(() -> new IllegalStateException("GL account " + c + " is not seeded")));
    }

    /**
     * Picks a cash-vault shard from a stable business key (idempotency key or transfer id).
     * The same key always hits the same shard, so a retry locks the same row.
     */
    public Long cashVaultId(String partitionKey) {
        int shard = Math.floorMod(partitionKey == null ? 0 : partitionKey.hashCode(), CASH_VAULT_SHARDS);
        String code = String.format("CASH_VAULT_%02d", shard);
        return shardIds.computeIfAbsent(code, c -> accounts.findByGlCode(c)
                .map(Account::getId)
                .orElseThrow(() -> new IllegalStateException("GL account " + c + " is not seeded")));
    }
}
