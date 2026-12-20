package com.finflow.identity.customer.application;

import com.finflow.identity.common.Masking;
import com.finflow.identity.common.pagination.CursorCodec;
import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.customer.domain.CustomerProfile;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.customer.domain.KycDocument;
import com.finflow.identity.customer.domain.KycStatus;
import com.finflow.identity.customer.domain.KycSubmission;
import com.finflow.identity.customer.domain.KycSubmissionStatus;
import com.finflow.identity.customer.dto.KycDocumentResponse;
import com.finflow.identity.customer.dto.KycSubmissionResponse;
import com.finflow.identity.customer.dto.SubmitKycRequest;
import com.finflow.identity.customer.persistence.CustomerProfileRepository;
import com.finflow.identity.customer.persistence.KycDocumentRepository;
import com.finflow.identity.customer.persistence.KycSubmissionRepository;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.outbox.IdentityEventTypes;
import com.finflow.identity.outbox.OutboxPublisher;
import com.finflow.identity.security.SensitiveDataHasher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Simulated KYC: customer submits a document number (stored as HMAC hash + last 4) and uploads files;
 * a BANK_EMPLOYEE/ADMIN with {@code kyc:review} approves or rejects. Approval moves the customer
 * PENDING_KYC → ACTIVE. There is no external e-KYC vendor.
 */
@Slf4j
@Service
public class KycService {

    static final int MAX_DOCUMENTS_PER_SUBMISSION = 5;

    private final KycSubmissionRepository kycSubmissionRepository;
    private final KycDocumentRepository kycDocumentRepository;
    private final CustomerProfileRepository customerProfileRepository;
    private final CustomerService customerService;
    private final DocumentStorage documentStorage;
    private final SensitiveDataHasher sensitiveDataHasher;
    private final OutboxPublisher outboxPublisher;
    private final AuditService auditService;

    public KycService(
            KycSubmissionRepository kycSubmissionRepository,
            KycDocumentRepository kycDocumentRepository,
            CustomerProfileRepository customerProfileRepository,
            CustomerService customerService,
            DocumentStorage documentStorage,
            SensitiveDataHasher sensitiveDataHasher,
            OutboxPublisher outboxPublisher,
            AuditService auditService
    ) {
        this.kycSubmissionRepository = kycSubmissionRepository;
        this.kycDocumentRepository = kycDocumentRepository;
        this.customerProfileRepository = customerProfileRepository;
        this.customerService = customerService;
        this.documentStorage = documentStorage;
        this.sensitiveDataHasher = sensitiveDataHasher;
        this.outboxPublisher = outboxPublisher;
        this.auditService = auditService;
    }

    @Transactional
    public KycSubmissionResponse submit(Long userId, SubmitKycRequest request) {
        CustomerProfile profile = customerProfileRepository.findByUserIdForUpdate(userId)
                .orElseThrow(CustomerService::profileNotFound);
        if (profile.getStatus() == CustomerStatus.BLOCKED || profile.isClosed()) {
            throw ApiException.forbidden("CUSTOMER_NOT_ELIGIBLE", "Customer cannot submit KYC in status " + profile.getStatus());
        }
        if (profile.getKycStatus() == KycStatus.APPROVED) {
            throw ApiException.conflict("KYC_ALREADY_APPROVED", "KYC is already approved");
        }
        if (kycSubmissionRepository.existsByUserIdAndStatus(userId, KycSubmissionStatus.SUBMITTED)) {
            throw ApiException.conflict("KYC_ALREADY_PENDING", "A KYC submission is already awaiting review");
        }
        String normalized = SensitiveDataHasher.normalize(request.documentNumber());
        if (!request.documentType().isValidNumber(normalized)) {
            throw ApiException.badRequest("INVALID_DOCUMENT_NUMBER",
                    "Document number format is invalid for " + request.documentType());
        }

        KycSubmission submission = kycSubmissionRepository.save(new KycSubmission(
                userId, request.documentType(), sensitiveDataHasher.hash(normalized), SensitiveDataHasher.last4(normalized)));
        profile.markKycPendingReview();

        outboxPublisher.publish(IdentityEventTypes.KYC_SUBMITTED, IdentityEventTypes.AGGREGATE_CUSTOMER,
                String.valueOf(userId), userId, Map.of("userId", userId));
        auditService.record(userId, null, "KYC_SUBMITTED", "KYC_SUBMISSION", String.valueOf(submission.getId()),
                "documentType=" + request.documentType());
        return toResponse(submission, List.of());
    }

    @Transactional
    public KycDocumentResponse uploadDocument(Long userId, Long submissionId, MultipartFile file) {
        KycSubmission submission = kycSubmissionRepository.findByIdForUpdate(submissionId)
                .filter(found -> found.getUserId().equals(userId))
                .orElseThrow(KycService::submissionNotFound);
        if (!submission.isPending()) {
            throw ApiException.conflict("KYC_ALREADY_REVIEWED", "Documents can only be added while the submission is pending");
        }
        if (kycDocumentRepository.countBySubmissionId(submissionId) >= MAX_DOCUMENTS_PER_SUBMISSION) {
            throw ApiException.conflict("KYC_DOCUMENT_LIMIT", "At most " + MAX_DOCUMENTS_PER_SUBMISSION + " documents per submission");
        }

        DocumentStorage.StoredDocument stored = documentStorage.store(userId, file);
        try {
            KycDocument document = kycDocumentRepository.save(new KycDocument(
                    submissionId, userId, stored.contentType(), stored.sizeBytes(), stored.sha256(), stored.storageKey()));
            auditService.record(userId, null, "KYC_DOCUMENT_UPLOADED", "KYC_SUBMISSION", String.valueOf(submissionId),
                    "documentId=" + document.getId() + ",contentType=" + stored.contentType() + ",sizeBytes=" + stored.sizeBytes());
            return toDocumentResponse(document);
        } catch (RuntimeException ex) {
            documentStorage.delete(stored.storageKey());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<KycSubmissionResponse> listMine(Long userId) {
        return kycSubmissionRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId).stream()
                .map(submission -> toResponse(submission, documentsOf(submission.getId())))
                .toList();
    }

    /** Pending submissions, newest first (blueprint cursor order). */
    @Transactional(readOnly = true)
    public CursorPage<KycSubmissionResponse> reviewQueue(Integer limit, String cursor) {
        int pageSize = CursorCodec.normalizeLimit(limit);
        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        PageRequest page = PageRequest.of(0, pageSize + 1);
        List<KycSubmission> rows = decoded == null
                ? kycSubmissionRepository.firstPage(KycSubmissionStatus.SUBMITTED, page)
                : kycSubmissionRepository.pageAfter(KycSubmissionStatus.SUBMITTED, decoded.createdAt(), decoded.id(), page);
        return CursorPage.of(rows, pageSize, KycSubmission::getCreatedAt, KycSubmission::getId,
                submission -> toResponse(submission, documentsOf(submission.getId())));
    }

    @Transactional(readOnly = true)
    public KycSubmissionResponse getForReview(Long submissionId) {
        KycSubmission submission = kycSubmissionRepository.findById(submissionId).orElseThrow(KycService::submissionNotFound);
        return toResponse(submission, documentsOf(submissionId));
    }

    public record DocumentContent(KycDocument document, Resource resource) {
    }

    @Transactional
    public DocumentContent loadDocumentForReview(Long reviewerUserId, Long submissionId, Long documentId) {
        KycDocument document = kycDocumentRepository.findByIdAndSubmissionId(documentId, submissionId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "Document not found"));
        auditService.record(reviewerUserId, null, "KYC_DOCUMENT_VIEWED", "KYC_SUBMISSION", String.valueOf(submissionId),
                "documentId=" + documentId);
        return new DocumentContent(document, documentStorage.load(document.getStorageKey()));
    }

    @Transactional
    public KycSubmissionResponse approve(Long reviewerUserId, Long submissionId) {
        KycSubmission submission = kycSubmissionRepository.findByIdForUpdate(submissionId)
                .orElseThrow(KycService::submissionNotFound);
        if (kycDocumentRepository.countBySubmissionId(submissionId) == 0) {
            throw ApiException.conflict("KYC_DOCUMENT_REQUIRED", "At least one document must be uploaded before approval");
        }
        submission.approve(reviewerUserId);

        Long customerUserId = submission.getUserId();
        CustomerProfile profile = customerProfileRepository.findByUserIdForUpdate(customerUserId)
                .orElseThrow(CustomerService::profileNotFound);
        profile.markKycApproved();
        outboxPublisher.publish(IdentityEventTypes.KYC_APPROVED, IdentityEventTypes.AGGREGATE_CUSTOMER,
                String.valueOf(customerUserId), customerUserId, Map.of("userId", customerUserId));
        auditService.record(reviewerUserId, null, "KYC_APPROVED", "KYC_SUBMISSION", String.valueOf(submissionId),
                "customerUserId=" + customerUserId);

        if (profile.getStatus() == CustomerStatus.PENDING_KYC) {
            customerService.applyStatusChange(reviewerUserId, profile, CustomerStatus.ACTIVE, "KYC approved");
        }
        log.info("KYC approved submissionId={} customerUserId={}", submissionId, customerUserId);
        return toResponse(submission, documentsOf(submissionId));
    }

    @Transactional
    public KycSubmissionResponse reject(Long reviewerUserId, Long submissionId, String reason) {
        KycSubmission submission = kycSubmissionRepository.findByIdForUpdate(submissionId)
                .orElseThrow(KycService::submissionNotFound);
        submission.reject(reviewerUserId, reason.trim());

        Long customerUserId = submission.getUserId();
        CustomerProfile profile = customerProfileRepository.findByUserIdForUpdate(customerUserId)
                .orElseThrow(CustomerService::profileNotFound);
        profile.markKycRejected();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", customerUserId);
        payload.put("reason", reason.trim());
        outboxPublisher.publish(IdentityEventTypes.KYC_REJECTED, IdentityEventTypes.AGGREGATE_CUSTOMER,
                String.valueOf(customerUserId), customerUserId, payload);
        auditService.record(reviewerUserId, null, "KYC_REJECTED", "KYC_SUBMISSION", String.valueOf(submissionId),
                "customerUserId=" + customerUserId);
        log.info("KYC rejected submissionId={} customerUserId={}", submissionId, customerUserId);
        return toResponse(submission, documentsOf(submissionId));
    }

    private List<KycDocumentResponse> documentsOf(Long submissionId) {
        return kycDocumentRepository.findBySubmissionIdOrderByIdAsc(submissionId).stream()
                .map(KycService::toDocumentResponse)
                .toList();
    }

    private static ApiException submissionNotFound() {
        return ApiException.notFound("KYC_SUBMISSION_NOT_FOUND", "KYC submission not found");
    }

    private static KycSubmissionResponse toResponse(KycSubmission submission, List<KycDocumentResponse> documents) {
        return new KycSubmissionResponse(
                submission.getId(),
                submission.getUserId(),
                submission.getDocumentType(),
                Masking.fromLast4(submission.getDocumentNumberLast4()),
                submission.getStatus(),
                submission.getReviewedBy(),
                submission.getReviewedAt(),
                submission.getRejectionReason(),
                submission.getCreatedAt(),
                documents
        );
    }

    private static KycDocumentResponse toDocumentResponse(KycDocument document) {
        return new KycDocumentResponse(
                document.getId(),
                document.getSubmissionId(),
                document.getContentType(),
                document.getSizeBytes(),
                document.getSha256(),
                document.getCreatedAt()
        );
    }
}
