package com.example.discharge.ledger.repository;

import com.example.discharge.ledger.domain.*;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface SourceDocumentRepository extends JpaRepository<SourceDocument, String> {
    List<SourceDocument> findByCaseIdOrderByRegisteredAtAsc(String caseId);
    Optional<SourceDocument> findByCaseIdAndSha256(String caseId, String sha256);
}
