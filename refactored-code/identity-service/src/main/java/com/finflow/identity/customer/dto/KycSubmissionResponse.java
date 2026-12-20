package com.finflow.identity.customer.dto;

import com.finflow.identity.customer.domain.KycDocumentType;
import com.finflow.identity.customer.domain.KycSubmissionStatus;

import java.time.Instant;
import java.util.List;

/** {@code documentNumberMasked} = {@code "******1234"}. */
public record KycSubmissionResponse(
        Long submissionId,
        Long userId,
        KycDocumentType documentType,
        String documentNumberMasked,
        KycSubmissionStatus status,
        Long reviewedBy,
        Instant reviewedAt,
        String rejectionReason,
        Instant submittedAt,
        List<KycDocumentResponse> documents
) {
}
