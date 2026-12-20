package com.finflow.wallet.saga;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BankTransferSagaRepository extends JpaRepository<BankTransferSaga, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from BankTransferSaga s where s.id = :id")
    Optional<BankTransferSaga> lockById(String id);

    @Query("""
            select s.id from BankTransferSaga s
            where s.status = com.finflow.wallet.saga.SagaStatus.PENDING and s.lastPublishedAt < :before
            order by s.lastPublishedAt asc
            """)
    List<String> findStalePendingIds(Instant before, Pageable pageable);

    List<BankTransferSaga> findByWalletIdOrderByCreatedAtDesc(Long walletId, Pageable pageable);
}
