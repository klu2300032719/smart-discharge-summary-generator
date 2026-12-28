package com.example.discharge.ledger.verification.repository;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A finding of one run. Append-only: every column is insert-only. Evidence is an immutable snapshot. */
@Entity
@Table(name = "verification_finding")
@Getter
@Setter
@NoArgsConstructor
public class VerificationFindingEntity {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "run_id", length = 36, nullable = false, updatable = false)
    private String runId;

    @Column(name = "case_id", length = 36, nullable = false, updatable = false)
    private String caseId;

    @Column(name = "rule_id", length = 8, nullable = false, updatable = false)
    private String ruleId;

    @Column(name = "rule_version", length = 16, nullable = false, updatable = false)
    private String ruleVersion;

    @Column(name = "finding_type", length = 40, nullable = false, updatable = false)
    private String findingType;

    /** PROVISIONAL review priority, not a clinical risk assessment. */
    @Column(name = "severity", length = 16, nullable = false, updatable = false)
    private String severity;

    @Column(name = "status", length = 24, nullable = false, updatable = false)
    private String status;

    @Column(name = "review_required", nullable = false, updatable = false)
    private boolean reviewRequired;

    @Column(name = "primary_fact_id", length = 36, nullable = false, updatable = false)
    private String primaryFactId;

    @Column(name = "comparison_fact_id", length = 36, updatable = false)
    private String comparisonFactId;

    @Column(name = "fingerprint", length = 64, nullable = false, updatable = false)
    private String fingerprint;

    @Column(name = "evidence_document_id", length = 64, nullable = false, updatable = false)
    private String evidenceDocumentId;

    @Column(name = "evidence_page_no", nullable = false, updatable = false)
    private int evidencePageNo;

    @Column(name = "evidence_text", nullable = false, updatable = false)
    private String evidenceText;

    @Column(name = "evidence_start", updatable = false)
    private Integer evidenceStart;

    @Column(name = "evidence_end", updatable = false)
    private Integer evidenceEnd;

    @Column(name = "evidence_page_hash", length = 64, updatable = false)
    private String evidencePageHash;

    @Column(name = "explanation_template", length = 100, nullable = false, updatable = false)
    private String explanationTemplate;

    /** JSON object (sorted keys). */
    @Column(name = "explanation_params", nullable = false, updatable = false)
    private String explanationParams;

    /** JSON object (sorted keys). */
    @Column(name = "details", nullable = false, updatable = false)
    private String details;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
