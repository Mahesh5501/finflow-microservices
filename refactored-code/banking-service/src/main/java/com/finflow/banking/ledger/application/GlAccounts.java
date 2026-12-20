package com.finflow.banking.ledger.application;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.persistence.AccountRepository;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Resolves GL account ids by code. Ids never change once seeded, so they are cached. */
@Component
public class GlAccounts {

    private final AccountRepository accounts;
    private final Map<GlCode, Long> ids = new ConcurrentHashMap<>();

    public GlAccounts(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Long id(GlCode code) {
        return ids.computeIfAbsent(code, c -> accounts.findByGlCode(c.name())
                .map(Account::getId)
                .orElseThrow(() -> new IllegalStateException("GL account " + c + " is not seeded")));
    }
}
