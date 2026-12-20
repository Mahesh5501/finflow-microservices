package com.finflow.credit.dispute;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DisputeRepository extends JpaRepository<Dispute, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Dispute d where d.id = :id")
    Optional<Dispute> findByIdForUpdate(@Param("id") Long id);

    boolean existsByCardTransactionId(Long cardTransactionId);

    @Query("select d from Dispute d where (:customerUserId is null or d.customerUserId = :customerUserId) "
            + "and (:status is null or d.status = :status) "
            + "and (d.createdAt < :ts or (d.createdAt = :ts and d.id < :id)) order by d.createdAt desc, d.id desc")
    List<Dispute> page(@Param("customerUserId") Long customerUserId, @Param("status") Dispute.Status status,
                       @Param("ts") Instant ts, @Param("id") Long id, Pageable pageable);
}
