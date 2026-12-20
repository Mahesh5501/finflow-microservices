package com.finflow.banking.account.persistence;

import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByAccountNumber(String accountNumber);

    Optional<Account> findByGlCode(String glCode);

    boolean existsByAccountNumber(String accountNumber);

    @Query("""
            select a from Account a
            where a.customerUserId = :customerUserId
              and (a.createdAt < :createdAt or (a.createdAt = :createdAt and a.id < :id))
            order by a.createdAt desc, a.id desc
            """)
    List<Account> pageByCustomer(@Param("customerUserId") Long customerUserId,
                                 @Param("createdAt") Instant createdAt,
                                 @Param("id") long id,
                                 Pageable pageable);

    @Query("""
            select a from Account a
            where a.type in :types
              and (a.createdAt < :createdAt or (a.createdAt = :createdAt and a.id < :id))
            order by a.createdAt desc, a.id desc
            """)
    List<Account> pageByTypes(@Param("types") List<AccountType> types,
                              @Param("createdAt") Instant createdAt,
                              @Param("id") long id,
                              Pageable pageable);
}
