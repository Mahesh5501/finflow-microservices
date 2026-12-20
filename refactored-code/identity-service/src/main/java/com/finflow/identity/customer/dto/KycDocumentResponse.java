package com.finflow.identity.customer.dto;

import java.time.Instant;

public record KycDocumentResponse(
        Long documentId,
        Long submissionId,
        String contentType,
        long sizeBytes,
        String sha256,
        Instant uploadedAt
) {
}
