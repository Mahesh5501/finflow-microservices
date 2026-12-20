package com.finflow.credit.loan.persistence;

import com.finflow.credit.loan.domain.LoanRepayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LoanRepaymentRepository extends JpaRepository<LoanRepayment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from LoanRepayment r where r.id = :id")
    Optional<LoanRepayment> findByIdForUpdate(@Param("id") Long id);

    boolean existsByLoanIdAndStatus(Long loanId, LoanRepayment.Status status);

    @Query("select r from LoanRepayment r where r.loanId = :loanId "
            + "and (r.createdAt < :ts or (r.createdAt = :ts and r.id < :id)) order by r.createdAt desc, r.id desc")
    List<LoanRepayment> page(@Param("loanId") Long loanId, @Param("ts") Instant ts, @Param("id") Long id,
                             Pageable pageable);
}
