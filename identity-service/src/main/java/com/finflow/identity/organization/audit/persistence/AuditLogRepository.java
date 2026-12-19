package com.finflow.identity.organization.audit.persistence;

import com.finflow.identity.organization.audit.domain.AuditLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findByOrgIdOrderByCreatedAtDesc(Long orgId);

    List<AuditLog> findByActionOrderByIdAsc(String action);

    @Query("select a from AuditLog a order by a.createdAt desc, a.id desc")
    List<AuditLog> firstPage(Pageable pageable);

    @Query("""
            select a from AuditLog a
             where a.createdAt < :createdAt
                or (a.createdAt = :createdAt and a.id < :id)
             order by a.createdAt desc, a.id desc
            """)
    List<AuditLog> pageAfter(@Param("createdAt") Instant createdAt, @Param("id") Long id, Pageable pageable);
}
