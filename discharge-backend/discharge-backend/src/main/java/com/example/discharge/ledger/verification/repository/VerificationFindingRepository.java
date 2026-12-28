package com.example.discharge.ledger.verification.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VerificationFindingRepository extends JpaRepository<VerificationFindingEntity, String> {
    List<VerificationFindingEntity> findByRunId(String runId);

    List<VerificationFindingEntity> findByCaseId(String caseId);
}
