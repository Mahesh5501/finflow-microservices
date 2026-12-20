package com.finflow.credit.loan.persistence;

import com.finflow.credit.loan.domain.LoanApplication;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LoanApplicationRepository extends JpaRepository<LoanApplication, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LoanApplication a where a.id = :id")
    Optional<LoanApplication> findByIdForUpdate(@Param("id") Long id);

    boolean existsByCustomerUserIdAndStatus(Long customerUserId, LoanApplication.Status status);

    @Query("select a from LoanApplication a where (:customerUserId is null or a.customerUserId = :customerUserId) "
            + "and (:status is null or a.status = :status) "
            + "and (a.createdAt < :ts or (a.createdAt = :ts and a.id < :id)) order by a.createdAt desc, a.id desc")
    List<LoanApplication> page(@Param("customerUserId") Long customerUserId,
                               @Param("status") LoanApplication.Status status,
                               @Param("ts") Instant ts, @Param("id") Long id, Pageable pageable);
}
