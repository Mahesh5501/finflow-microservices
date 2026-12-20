package com.finflow.identity.customer.dto;

import com.finflow.identity.customer.domain.KycDocumentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The document number is validated per type, hashed and reduced to last 4 — never stored or logged raw. */
public record SubmitKycRequest(
        @NotNull KycDocumentType documentType,
        @NotBlank @Size(max = 32) String documentNumber
) {
    @Override
    public String toString() {
        return "SubmitKycRequest[documentType=" + documentType + ", documentNumber=****]";
    }
}
