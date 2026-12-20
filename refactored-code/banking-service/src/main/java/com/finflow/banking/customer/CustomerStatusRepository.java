package com.finflow.banking.customer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface CustomerStatusRepository extends JpaRepository<CustomerStatusRecord, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CustomerStatusRecord c where c.customerUserId = :id")
    Optional<CustomerStatusRecord> lockById(@Param("id") Long id);
}
