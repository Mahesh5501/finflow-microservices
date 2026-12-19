package com.finflow.identity.organization.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Append-only audit trail (actor, action, resource, result, correlationId, timestamp).
 * {@code details} must never contain PII values (emails, names, document numbers, tokens).
 */
@Getter
@Entity
@Table(name = "audit_log")
public class AuditLog {

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_FAILURE = "FAILURE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "audit_id")
    private Long id;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "org_id")
    private Long orgId;

    @Column(name = "action", nullable = false, length = 64)
    private String action;

    @Column(name = "resource_type", nullable = false, length = 64)
    private String resourceType;

    @Column(name = "resource_id", length = 64)
    private String resourceId;

    @Column(name = "result", nullable = false, length = 20)
    private String result;

    @Column(name = "details", length = 512)
    private String details;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    public AuditLog(Long actorUserId, Long orgId, String action, String resourceType, String resourceId, String details) {
        this(actorUserId, orgId, action, resourceType, resourceId, RESULT_SUCCESS, details, null);
    }

    public AuditLog(Long actorUserId, Long orgId, String action, String resourceType, String resourceId,
                    String result, String details, String correlationId) {
        this.actorUserId = actorUserId;
        this.orgId = orgId;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.result = result;
        this.details = details == null ? null : details.substring(0, Math.min(details.length(), 512));
        this.correlationId = correlationId;
        // Millisecond precision keeps cursor pagination exact.
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
