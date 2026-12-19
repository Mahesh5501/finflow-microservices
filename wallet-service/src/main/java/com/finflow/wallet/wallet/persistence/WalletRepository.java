package com.finflow.wallet.wallet.persistence;

import com.finflow.wallet.wallet.domain.AccountType;
import com.finflow.wallet.wallet.domain.SystemAccount;
import com.finflow.wallet.wallet.domain.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Customer wallets and system accounts ({@code wallet_accounts}). Locking lives in the ledger service. */
public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByUserIdAndCurrency(Long userId, String currency);

    List<Wallet> findByUserIdOrderByIdAsc(Long userId);

    boolean existsByUserIdAndCurrency(Long userId, String currency);

    Optional<Wallet> findBySystemCodeAndCurrency(SystemAccount systemCode, String currency);

    List<Wallet> findByAccountType(AccountType accountType);

    @Query("select coalesce(sum(w.balance), 0) from Wallet w where w.accountType = :type and w.currency = :currency")
    BigDecimal sumBalanceByTypeAndCurrency(AccountType type, String currency);
}
