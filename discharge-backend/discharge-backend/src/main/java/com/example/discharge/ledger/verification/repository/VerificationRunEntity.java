package com.example.discharge.ledger.verification.repository;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One verification run. Inserted RUNNING and finished exactly once (COMPLETED or FAILED); only the finishing
 * fields change. activeKey equals the case id while RUNNING and is null afterwards (single-flight guard).
 */
@Entity
@Table(name = "verification_run")
@Getter
@Setter
@NoArgsConstructor
public class VerificationRunEntity {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "case_id", length = 36, nullable = false, updatable = false)
    private String caseId;

    @Column(name = "scope", length = 16, nullable = false, updatable = false)
    private String scope;

    @Column(name = "document_id", length = 36, updatable = false)
    private String documentId;

    @Column(name = "fact_id", length = 36, updatable = false)
    private String factId;

    @Column(name = "trigger_type", length = 24, nullable = false, updatable = false)
    private String triggerType;

    @Column(name = "ruleset_version", length = 40, nullable = false, updatable = false)
    private String rulesetVersion;

    @Column(name = "engine_version", length = 40, nullable = false, updatable = false)
    private String engineVersion;

    @Column(name = "config_hash", length = 64, nullable = false, updatable = false)
    private String configHash;

    @Column(name = "input_hash", length = 64)
    private String inputHash;

    @Column(name = "status", length = 16, nullable = false)
    private String status;

    @Column(name = "findings_created", nullable = false)
    private int findingsCreated;

    @Column(name = "facts_assessed", nullable = false)
    private int factsAssessed;

    @Column(name = "facts_stale", nullable = false)
    private int factsStale;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "requested_by", length = 64, nullable = false, updatable = false)
    private String requestedBy;

    @Column(name = "error_message", length = 2000)
    private String errorMessage;

    @Column(name = "active_key", length = 36)
    private String activeKey;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
