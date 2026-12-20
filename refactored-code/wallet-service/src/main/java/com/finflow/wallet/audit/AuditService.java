package com.finflow.wallet.audit;

import com.finflow.wallet.common.CorrelationId;
import com.finflow.wallet.common.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes {@code audit_log} rows. Successful operations audit inside the business transaction
 * (so the row exists iff the change committed).
 */
@Service
public class AuditService {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";
    public static final String SYSTEM_ACTOR = "system";

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(String actor, String action, String resourceType, String resourceId, String result, String details) {
        repository.save(new AuditLog(
                actor == null ? SYSTEM_ACTOR : actor,
                action,
                resourceType,
                resourceId,
                result,
                details,
                CorrelationId.current(),
                Money.now()
        ));
    }
}
