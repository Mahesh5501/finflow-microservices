package com.finflow.identity.customer.api;

import com.finflow.identity.customer.application.KycService;
import com.finflow.identity.customer.dto.KycDocumentResponse;
import com.finflow.identity.customer.dto.KycSubmissionResponse;
import com.finflow.identity.customer.dto.SubmitKycRequest;
import com.finflow.identity.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** Customer-side KYC: submit a document number, upload document files, view own submissions. */
@Tag(name = "KYC (customer)")
@RestController
@RequestMapping("/api/v1/customers/me/kyc")
public class KycController {

    private final KycService kycService;

    public KycController(KycService kycService) {
        this.kycService = kycService;
    }

    @Operation(summary = "Submit KYC (document number stored as hash + last 4)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('profile:write')")
    public KycSubmissionResponse submit(Authentication authentication, @Valid @RequestBody SubmitKycRequest request) {
        return kycService.submit(caller(authentication).userId(), request);
    }

    @Operation(summary = "Own KYC submissions, newest first")
    @GetMapping
    @PreAuthorize("hasAuthority('profile:read')")
    public List<KycSubmissionResponse> mine(Authentication authentication) {
        return kycService.listMine(caller(authentication).userId());
    }

    @Operation(summary = "Upload a KYC document (PDF/JPEG/PNG, max 5 MB)")
    @PostMapping(path = "/{submissionId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('profile:write')")
    public KycDocumentResponse upload(Authentication authentication, @PathVariable Long submissionId,
                                      @RequestPart("file") MultipartFile file) {
        return kycService.uploadDocument(caller(authentication).userId(), submissionId, file);
    }

    private static AuthenticatedUser caller(Authentication authentication) {
        return (AuthenticatedUser) authentication.getPrincipal();
    }
}
