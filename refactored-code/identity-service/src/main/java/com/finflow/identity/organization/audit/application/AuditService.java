package com.finflow.identity.organization.audit.application;

import com.finflow.identity.common.pagination.CursorCodec;
import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.common.web.CorrelationIdFilter;
import com.finflow.identity.organization.audit.domain.AuditLog;
import com.finflow.identity.organization.audit.dto.AuditLogResponse;
import com.finflow.identity.organization.audit.persistence.AuditLogRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Records identity/security actions (joins the caller's transaction) and maps stored rows to responses.
 * Callers pass ids/codes only — never emails, names, tokens or document numbers in {@code details}.
 * No compliance guarantee is implied.
 */
@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(Long actorUserId, Long orgId, String action, String resourceType, String resourceId, String details) {
        save(actorUserId, orgId, action, resourceType, resourceId, AuditLog.RESULT_SUCCESS, details);
    }

    @Transactional
    public void recordFailure(Long actorUserId, String action, String resourceType, String resourceId, String details) {
        save(actorUserId, null, action, resourceType, resourceId, AuditLog.RESULT_FAILURE, details);
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> listForOrg(Long orgId) {
        return auditLogRepository.findByOrgIdOrderByCreatedAtDesc(orgId).stream()
                .map(AuditService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public CursorPage<AuditLogResponse> listAll(Integer limit, String cursor) {
        int pageSize = CursorCodec.normalizeLimit(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, pageSize + 1);
        List<AuditLog> rows = decoded == null
                ? auditLogRepository.firstPage(page)
                : auditLogRepository.pageAfter(decoded.createdAt(), decoded.id(), page);
        return CursorPage.of(rows, pageSize, AuditLog::getCreatedAt, AuditLog::getId, AuditService::toResponse);
    }

    private void save(Long actorUserId, Long orgId, String action, String resourceType, String resourceId,
                      String result, String details) {
        auditLogRepository.save(new AuditLog(actorUserId, orgId, action, resourceType, resourceId, result, details,
                CorrelationIdFilter.current()));
    }

    private static AuditLogResponse toResponse(AuditLog entry) {
        return new AuditLogResponse(
                entry.getId(),
                entry.getActorUserId(),
                entry.getOrgId(),
                entry.getAction(),
                entry.getResourceType(),
                entry.getResourceId(),
                entry.getDetails(),
                entry.getCreatedAt(),
                entry.getResult(),
                entry.getCorrelationId()
        );
    }
}
