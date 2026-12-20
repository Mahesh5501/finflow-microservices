package com.finflow.credit.audit;

import com.finflow.credit.common.CorrelationIdFilter;
import com.finflow.credit.common.Times;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Audit trail for state-changing money/security operations. Details must never contain PII, PAN, PIN or CVV.
 */
@Service
public class AuditService {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";
    public static final String SYSTEM = "system";

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Joins the business transaction: the audit row commits or rolls back with the change. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(String actor, String action, String resourceType, Object resourceId, String result,
                       String details) {
        repository.save(build(actor, action, resourceType, resourceId, result, details));
    }

    /** Independent transaction so failed/declined attempts are audited even when the caller rolls back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIsolated(String actor, String action, String resourceType, Object resourceId, String result,
                               String details) {
        repository.save(build(actor, action, resourceType, resourceId, result, details));
    }

    private AuditLog build(String actor, String action, String resourceType, Object resourceId, String result,
                           String details) {
        String truncated = details != null && details.length() > 1000 ? details.substring(0, 1000) : details;
        return new AuditLog(actor, action, resourceType, resourceId == null ? null : String.valueOf(resourceId),
                result, truncated, MDC.get(CorrelationIdFilter.MDC_KEY), Times.now(clock));
    }
}
