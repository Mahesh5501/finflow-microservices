package com.finflow.banking.audit;

import com.finflow.banking.common.web.CorrelationIdFilter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/**
 * Writes audit_log rows. Success entries join the business transaction; failure entries are written after the
 * business transaction rolled back (callers invoke {@link #failure} outside it), so no extra connection is held.
 * Details must never contain PII, full account numbers or tokens.
 */
@Service
public class AuditService {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public void success(String actor, String action, String resourceType, String resourceId, String details) {
        write(actor, action, resourceType, resourceId, SUCCESS, details);
    }

    @Transactional
    public void failure(String actor, String action, String resourceType, String resourceId, String details) {
        write(actor, action, resourceType, resourceId, FAILURE, details);
    }

    private void write(String actor, String action, String resourceType, String resourceId, String result,
                       String details) {
        repository.save(new AuditLog(actor, action, resourceType, resourceId, result, details,
                CorrelationIdFilter.current(), clock.instant().truncatedTo(ChronoUnit.MILLIS)));
    }
}
