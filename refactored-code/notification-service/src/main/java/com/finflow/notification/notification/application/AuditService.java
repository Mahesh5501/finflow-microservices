package com.finflow.notification.notification.application;

import com.finflow.notification.common.CorrelationId;
import com.finflow.notification.notification.domain.AuditLogEntry;
import com.finflow.notification.notification.persistence.AuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
public class AuditService {

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public void record(Long actorUserId, String action, String resource, String result) {
        repository.save(new AuditLogEntry(actorUserId, action, resource, result, CorrelationId.current(), clock.instant()));
    }
}
