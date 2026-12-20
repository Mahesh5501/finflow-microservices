package com.finflow.credit.billing.persistence;

import com.finflow.credit.billing.domain.CardPayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CardPaymentRepository extends JpaRepository<CardPayment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CardPayment p where p.id = :id")
    Optional<CardPayment> findByIdForUpdate(@Param("id") Long id);

    @Query("select coalesce(sum(p.amount), 0) from CardPayment p where p.cardAccountId = :accountId and p.status = :status")
    BigDecimal sumByStatus(@Param("accountId") Long accountId, @Param("status") CardPayment.Status status);

    @Query("select p from CardPayment p where p.cardAccountId = :accountId "
            + "and (p.createdAt < :ts or (p.createdAt = :ts and p.id < :id)) order by p.createdAt desc, p.id desc")
    List<CardPayment> page(@Param("accountId") Long accountId, @Param("ts") Instant ts, @Param("id") Long id,
                           Pageable pageable);
}
