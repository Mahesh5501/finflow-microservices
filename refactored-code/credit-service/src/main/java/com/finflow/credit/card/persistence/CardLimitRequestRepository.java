package com.finflow.credit.card.persistence;

import com.finflow.credit.card.domain.CardLimitRequest;
import com.finflow.credit.card.domain.LimitRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardLimitRequestRepository extends JpaRepository<CardLimitRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CardLimitRequest r where r.id = :id")
    Optional<CardLimitRequest> findByIdForUpdate(@Param("id") Long id);

    boolean existsByCardAccountIdAndStatus(Long cardAccountId, LimitRequestStatus status);

    @Query("select r from CardLimitRequest r where (:customerUserId is null or r.customerUserId = :customerUserId) "
            + "and (:status is null or r.status = :status) "
            + "and (r.createdAt < :ts or (r.createdAt = :ts and r.id < :id)) order by r.createdAt desc, r.id desc")
    List<CardLimitRequest> page(@Param("customerUserId") Long customerUserId,
                                @Param("status") LimitRequestStatus status,
                                @Param("ts") Instant ts, @Param("id") Long id, Pageable pageable);
}
