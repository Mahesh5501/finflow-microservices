package com.finflow.identity.customer.persistence;

import com.finflow.identity.customer.domain.KycSubmission;
import com.finflow.identity.customer.domain.KycSubmissionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface KycSubmissionRepository extends JpaRepository<KycSubmission, Long> {

    List<KycSubmission> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    boolean existsByUserIdAndStatus(Long userId, KycSubmissionStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from KycSubmission s where s.id = :id")
    Optional<KycSubmission> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select s from KycSubmission s
             where s.status = :status
             order by s.createdAt desc, s.id desc
            """)
    List<KycSubmission> firstPage(@Param("status") KycSubmissionStatus status, Pageable pageable);

    @Query("""
            select s from KycSubmission s
             where s.status = :status
               and (s.createdAt < :createdAt or (s.createdAt = :createdAt and s.id < :id))
             order by s.createdAt desc, s.id desc
            """)
    List<KycSubmission> pageAfter(@Param("status") KycSubmissionStatus status, @Param("createdAt") Instant createdAt,
                                  @Param("id") Long id, Pageable pageable);
}
