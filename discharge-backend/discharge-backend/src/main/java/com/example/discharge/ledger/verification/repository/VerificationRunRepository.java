package com.example.discharge.ledger.verification.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface VerificationRunRepository extends JpaRepository<VerificationRunEntity, String> {
    Optional<VerificationRunEntity> findByActiveKey(String activeKey);

    List<VerificationRunEntity> findByCaseIdOrderByStartedAtAsc(String caseId);
}
