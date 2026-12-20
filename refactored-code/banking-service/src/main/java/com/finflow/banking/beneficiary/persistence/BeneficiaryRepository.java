package com.finflow.banking.beneficiary.persistence;

import com.finflow.banking.beneficiary.domain.Beneficiary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BeneficiaryRepository extends JpaRepository<Beneficiary, Long> {

    List<Beneficiary> findByAccountIdOrderByCreatedAtAscIdAsc(Long accountId);

    long countByAccountId(Long accountId);

    boolean existsByAccountIdAndNicknameIgnoreCase(Long accountId, String nickname);

    boolean existsByAccountIdAndIfscAndAccountNumber(Long accountId, String ifsc, String accountNumber);

    Optional<Beneficiary> findByIdAndAccountId(Long id, Long accountId);
}
