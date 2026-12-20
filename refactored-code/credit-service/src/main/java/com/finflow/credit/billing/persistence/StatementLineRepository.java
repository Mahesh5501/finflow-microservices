package com.finflow.credit.billing.persistence;

import com.finflow.credit.billing.domain.StatementLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StatementLineRepository extends JpaRepository<StatementLine, Long> {

    List<StatementLine> findByStatementIdOrderByPostedAtAscIdAsc(Long statementId);
}
