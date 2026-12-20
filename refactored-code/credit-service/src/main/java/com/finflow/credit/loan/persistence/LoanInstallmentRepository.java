package com.finflow.credit.loan.persistence;

import com.finflow.credit.loan.domain.LoanInstallment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface LoanInstallmentRepository extends JpaRepository<LoanInstallment, Long> {

    List<LoanInstallment> findByLoanIdOrderByInstallmentNumberAsc(Long loanId);

    @Query("select distinct i.loanId from LoanInstallment i where i.status in :statuses and i.dueDate < :asOf "
            + "order by i.loanId")
    List<Long> findLoanIdsWithDueBefore(@Param("statuses") Collection<LoanInstallment.Status> statuses,
                                        @Param("asOf") LocalDate asOf);
}
