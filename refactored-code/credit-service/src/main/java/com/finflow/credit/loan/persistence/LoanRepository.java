package com.finflow.credit.loan.persistence;

import com.finflow.credit.loan.domain.Loan;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LoanRepository extends JpaRepository<Loan, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Loan l where l.id = :id")
    Optional<Loan> findByIdForUpdate(@Param("id") Long id);

    @Query("select l from Loan l where (:customerUserId is null or l.customerUserId = :customerUserId) "
            + "and (:status is null or l.status = :status) "
            + "and (l.createdAt < :ts or (l.createdAt = :ts and l.id < :id)) order by l.createdAt desc, l.id desc")
    List<Loan> page(@Param("customerUserId") Long customerUserId, @Param("status") Loan.Status status,
                    @Param("ts") Instant ts, @Param("id") Long id, Pageable pageable);
}
