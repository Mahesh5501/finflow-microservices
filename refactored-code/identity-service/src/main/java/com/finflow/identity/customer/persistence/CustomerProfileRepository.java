package com.finflow.identity.customer.persistence;

import com.finflow.identity.customer.domain.CustomerProfile;
import com.finflow.identity.customer.domain.CustomerStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CustomerProfileRepository extends JpaRepository<CustomerProfile, Long> {

    Optional<CustomerProfile> findByUserId(Long userId);

    /** Serializes status changes / KYC decisions for one customer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CustomerProfile c where c.userId = :userId")
    Optional<CustomerProfile> findByUserIdForUpdate(@Param("userId") Long userId);

    boolean existsByTaxIdHashAndUserIdNot(String taxIdHash, Long userId);

    @Query("""
            select c from CustomerProfile c
             where (:status is null or c.status = :status)
             order by c.createdAt desc, c.id desc
            """)
    List<CustomerProfile> firstPage(@Param("status") CustomerStatus status, Pageable pageable);

    @Query("""
            select c from CustomerProfile c
             where (:status is null or c.status = :status)
               and (c.createdAt < :createdAt or (c.createdAt = :createdAt and c.id < :id))
             order by c.createdAt desc, c.id desc
            """)
    List<CustomerProfile> pageAfter(@Param("status") CustomerStatus status, @Param("createdAt") Instant createdAt,
                                    @Param("id") Long id, Pageable pageable);
}
