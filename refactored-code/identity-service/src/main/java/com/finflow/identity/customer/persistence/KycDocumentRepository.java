package com.finflow.identity.customer.persistence;

import com.finflow.identity.customer.domain.KycDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface KycDocumentRepository extends JpaRepository<KycDocument, Long> {

    List<KycDocument> findBySubmissionIdOrderByIdAsc(Long submissionId);

    long countBySubmissionId(Long submissionId);

    Optional<KycDocument> findByIdAndSubmissionId(Long id, Long submissionId);
}
