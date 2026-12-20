package com.finflow.credit.card.persistence;

import com.finflow.credit.card.domain.CardApplication;
import com.finflow.credit.card.domain.CardApplicationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardApplicationRepository extends JpaRepository<CardApplication, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CardApplication a where a.id = :id")
    Optional<CardApplication> findByIdForUpdate(@Param("id") Long id);

    boolean existsByCustomerUserIdAndStatus(Long customerUserId, CardApplicationStatus status);

    @Query("select a from CardApplication a where (:customerUserId is null or a.customerUserId = :customerUserId) "
            + "and (:status is null or a.status = :status) "
            + "and (a.createdAt < :ts or (a.createdAt = :ts and a.id < :id)) order by a.createdAt desc, a.id desc")
    List<CardApplication> page(@Param("customerUserId") Long customerUserId,
                               @Param("status") CardApplicationStatus status,
                               @Param("ts") Instant ts, @Param("id") Long id, Pageable pageable);
}
