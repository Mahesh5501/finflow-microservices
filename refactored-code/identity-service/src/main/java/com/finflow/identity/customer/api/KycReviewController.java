package com.finflow.identity.customer.api;

import com.finflow.identity.common.pagination.CursorPage;
import com.finflow.identity.customer.application.KycService;
import com.finflow.identity.customer.dto.KycSubmissionResponse;
import com.finflow.identity.customer.dto.RejectKycRequest;
import com.finflow.identity.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Employee review queue ({@code kyc:review}). Reviewers cannot decide their own submission. */
@Tag(name = "KYC review (staff)")
@RestController
@RequestMapping("/api/v1/kyc/reviews")
@PreAuthorize("hasAuthority('kyc:review')")
public class KycReviewController {

    private final KycService kycService;

    public KycReviewController(KycService kycService) {
        this.kycService = kycService;
    }

    @Operation(summary = "Pending KYC submissions (cursor pagination)")
    @GetMapping
    public CursorPage<KycSubmissionResponse> queue(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        return kycService.reviewQueue(limit, cursor);
    }

    @Operation(summary = "One KYC submission with document metadata")
    @GetMapping("/{submissionId}")
    public KycSubmissionResponse get(@PathVariable Long submissionId) {
        return kycService.getForReview(submissionId);
    }

    @Operation(summary = "Download a KYC document for review (audited)")
    @GetMapping("/{submissionId}/documents/{documentId}/content")
    public ResponseEntity<Resource> content(Authentication authentication, @PathVariable Long submissionId,
                                            @PathVariable Long documentId) {
        KycService.DocumentContent content = kycService.loadDocumentForReview(caller(authentication).userId(), submissionId, documentId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.document().getContentType()))
                .contentLength(content.document().getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("kyc-document-" + documentId).build().toString())
                .header("X-Content-SHA256", content.document().getSha256())
                .body(content.resource());
    }

    @Operation(summary = "Approve KYC → customer ACTIVE")
    @PostMapping("/{submissionId}/approve")
    public KycSubmissionResponse approve(Authentication authentication, @PathVariable Long submissionId) {
        return kycService.approve(caller(authentication).userId(), submissionId);
    }

    @Operation(summary = "Reject KYC with a reason (customer may resubmit)")
    @PostMapping("/{submissionId}/reject")
    public KycSubmissionResponse reject(Authentication authentication, @PathVariable Long submissionId,
                                        @Valid @RequestBody RejectKycRequest request) {
        return kycService.reject(caller(authentication).userId(), submissionId, request.reason());
    }

    private static AuthenticatedUser caller(Authentication authentication) {
        return (AuthenticatedUser) authentication.getPrincipal();
    }
}
