package com.finflow.commerce.audit;

import com.finflow.commerce.observability.CorrelationId;
import com.finflow.commerce.security.CallerContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes audit rows. {@link #record} joins the caller's transaction so the audit entry commits with the
 * state change; {@link #recordFailure} uses its own transaction so failures survive the caller's rollback.
 */
@Service
public class AuditService {

    public static final String ORDER = "ORDER";
    public static final String RETURN = "RETURN";

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(String action, String resourceType, Object resourceId, String details) {
        repository.save(new AuditLog(CallerContext.actor(), action, resourceType, String.valueOf(resourceId),
                "SUCCESS", details, CorrelationId.current()));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String action, String resourceType, Object resourceId, String details) {
        repository.save(new AuditLog(CallerContext.actor(), action, resourceType, String.valueOf(resourceId),
                "FAILURE", details, CorrelationId.current()));
    }
}
