package com.finflow.credit.banking;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BankRequestRepository extends JpaRepository<BankRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BankRequest r where r.requestId = :requestId")
    Optional<BankRequest> findByRequestIdForUpdate(@Param("requestId") String requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BankRequest r where r.id = :id")
    Optional<BankRequest> findByIdForUpdate(@Param("id") Long id);

    Optional<BankRequest> findByRequestId(String requestId);

    @Query("select r.id from BankRequest r where r.status = :status "
            + "and r.lastPublishedAt < :before and r.publishCount < :maxPublishes order by r.id")
    List<Long> findStale(@Param("status") BankRequest.Status status, @Param("before") Instant before,
                         @Param("maxPublishes") int maxPublishes);

    long countByStatusAndPublishCountGreaterThanEqual(BankRequest.Status status, int publishCount);
}
