package com.finflow.banking.transaction.persistence;

import com.finflow.banking.transaction.domain.ExternalTransfer;
import com.finflow.banking.transaction.domain.ExternalTransferStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ExternalTransferRepository extends JpaRepository<ExternalTransfer, String> {

    boolean existsByAccountIdAndStatus(Long accountId, ExternalTransferStatus status);

    Optional<ExternalTransfer> findByJournalId(String journalId);

    @Query("select t.id from ExternalTransfer t where t.status = :status and t.settleAfter <= :now order by t.settleAfter")
    List<String> findDueIds(@Param("status") ExternalTransferStatus status, @Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ExternalTransfer t where t.id = :id")
    Optional<ExternalTransfer> lockById(@Param("id") String id);
}
