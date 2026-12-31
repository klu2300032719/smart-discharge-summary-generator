package com.example.discharge.ledger.verification.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FactVerificationResultRepository extends JpaRepository<FactVerificationResultEntity, String> {
    List<FactVerificationResultEntity> findByRunId(String runId);

    List<FactVerificationResultEntity> findByFactId(String factId);
}
