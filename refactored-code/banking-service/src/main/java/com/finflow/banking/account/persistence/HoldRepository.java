package com.finflow.banking.account.persistence;

import com.finflow.banking.account.domain.Hold;
import com.finflow.banking.account.domain.HoldStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface HoldRepository extends JpaRepository<Hold, Long> {

    boolean existsByAccountIdAndStatus(Long accountId, HoldStatus status);

    List<Hold> findByAccountIdOrderByCreatedAtDescIdDesc(Long accountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hold h where h.id = :id")
    Optional<Hold> lockById(@Param("id") Long id);

    @Query("select h.id from Hold h where h.status = :status and h.expiresAt is not null and h.expiresAt <= :now order by h.expiresAt")
    List<Long> findExpiredIds(@Param("status") HoldStatus status, @Param("now") Instant now, Pageable pageable);
}
