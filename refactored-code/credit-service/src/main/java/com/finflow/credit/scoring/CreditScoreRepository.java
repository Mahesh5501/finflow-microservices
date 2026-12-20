package com.finflow.credit.scoring;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CreditScoreRepository extends JpaRepository<CreditScoreRecord, Long> {
}
