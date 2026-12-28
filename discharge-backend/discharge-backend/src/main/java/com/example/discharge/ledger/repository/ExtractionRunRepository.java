package com.example.discharge.ledger.repository;

import com.example.discharge.ledger.domain.*;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ExtractionRunRepository extends JpaRepository<ExtractionRun, String> {
    List<ExtractionRun> findByCaseIdOrderByStartedAtAsc(String caseId);
    boolean existsByDocumentIdAndStatus(String documentId, RunStatus status);
}
