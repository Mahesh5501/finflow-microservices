package com.finflow.banking.saga;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SagaRequestRepository extends JpaRepository<SagaRequest, Long> {

    Optional<SagaRequest> findByRequestTypeAndRequestId(SagaType requestType, String requestId);
}
