package com.example.discharge.ledger.repository;

import com.example.discharge.ledger.domain.*;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * Direct access to facts. Only the ledger service layer may use this repository
 * (enforced by an ArchUnit test) so that patient-facing code cannot bypass
 * the ApprovedFactsProvider.
 */
public interface ClinicalFactRepository extends JpaRepository<ClinicalFact, String>, JpaSpecificationExecutor<ClinicalFact> {
    List<ClinicalFact> findByCaseId(String caseId);
    List<ClinicalFact> findByCaseIdAndStatus(String caseId, FactStatus status);
    List<ClinicalFact> findByGroupId(String groupId);
    List<ClinicalFact> findByConflictGroupId(String conflictGroupId);
    List<ClinicalFact> findByCaseIdAndFactType(String caseId, FactType factType);
}
