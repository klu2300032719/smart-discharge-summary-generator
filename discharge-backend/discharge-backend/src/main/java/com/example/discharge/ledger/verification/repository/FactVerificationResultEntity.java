package com.example.discharge.ledger.verification.repository;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Per-fact, per-run result on all three epistemic levels. Append-only. clinicalValidationState is always NOT_ASSESSED. */
@Entity
@Table(name = "fact_verification_result")
@Getter
@Setter
@NoArgsConstructor
public class FactVerificationResultEntity {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "run_id", length = 36, nullable = false, updatable = false)
    private String runId;

    @Column(name = "fact_id", length = 36, nullable = false, updatable = false)
    private String factId;

    @Column(name = "fact_version", nullable = false, updatable = false)
    private long factVersion;

    @Column(name = "fact_content_hash", length = 64, nullable = false, updatable = false)
    private String factContentHash;

    @Column(name = "evidence_state", length = 16, nullable = false, updatable = false)
    private String evidenceState;

    @Column(name = "support_state", length = 24, nullable = false, updatable = false)
    private String supportState;

    @Column(name = "clinical_validation_state", length = 16, nullable = false, updatable = false)
    private String clinicalValidationState;

    /** JSON array of rule outcomes. */
    @Column(name = "rule_outcomes", nullable = false, updatable = false)
    private String ruleOutcomes;

    @Column(name = "ruleset_version", length = 40, nullable = false, updatable = false)
    private String rulesetVersion;

    @Column(name = "input_hash", length = 64, nullable = false, updatable = false)
    private String inputHash;

    /** true if the fact changed while the run was in progress: this result must not be relied upon. */
    @Column(name = "stale", nullable = false, updatable = false)
    private boolean stale;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
