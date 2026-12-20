package com.finflow.credit.card.persistence;

import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardAccountStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CardAccountRepository extends JpaRepository<CardAccount, Long> {

    /** SELECT ... FOR UPDATE: every balance mutation goes through this lock (account before card). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CardAccount a where a.id = :id")
    Optional<CardAccount> findByIdForUpdate(@Param("id") Long id);

    @Query("select a.id from CardAccount a where a.cycleDay = :cycleDay and a.status in :statuses order by a.id")
    List<Long> findIdsForCycle(@Param("cycleDay") int cycleDay, @Param("statuses") Collection<CardAccountStatus> statuses);

    List<CardAccount> findByCustomerUserIdOrderByIdDesc(Long customerUserId);
}
