package com.finflow.banking.ledger.persistence;

import com.finflow.banking.ledger.domain.JournalEntry;
import com.finflow.banking.ledger.domain.JournalType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from JournalEntry j where j.id = :id")
    Optional<JournalEntry> lockById(@Param("id") String id);

    @Query("select distinct j from JournalEntry j left join fetch j.postings where j.id = :id")
    Optional<JournalEntry> findWithPostings(@Param("id") String id);

    long countByTypeAndReference(JournalType type, String reference);
}
