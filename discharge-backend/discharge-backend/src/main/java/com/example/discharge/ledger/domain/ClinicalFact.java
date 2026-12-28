package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One clinical fact with full provenance.
 *
 * Immutable after creation: extracted_value and every provenance column.
 * Mutable only through FactService (which writes an append-only FactRevision):
 * current_value, status, conflict_group_id, grounding is never changed.
 */
@Entity
@Table(name = "clinical_fact")
@Getter
@Setter
@NoArgsConstructor
public class ClinicalFact {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "case_id", length = 36, nullable = false, updatable = false)
    private String caseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "fact_type", length = 30, nullable = false, updatable = false)
    private FactType factType;

    /** Ties together the fields of one medication entry (name, dose, frequency, ...). */
    @Column(name = "group_id", length = 36, updatable = false)
    private String groupId;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", length = 20, nullable = false, updatable = false)
    private FactOrigin origin;

    /** Value exactly as first extracted/entered. Never changes. */
    @Column(name = "extracted_value", nullable = false, updatable = false)
    private String extractedValue;

    /** Value after clinician corrections (equals extracted_value until corrected). */
    @Column(name = "current_value", nullable = false)
    private String currentValue;

    @Column(name = "document_id", length = 36, nullable = false, updatable = false)
    private String documentId;

    @Column(name = "page_no", nullable = false, updatable = false)
    private int pageNo;

    @Column(name = "evidence_text", nullable = false, updatable = false)
    private String evidenceText;

    @Column(name = "evidence_start", updatable = false)
    private Integer evidenceStart;

    @Column(name = "evidence_end", updatable = false)
    private Integer evidenceEnd;

    /** OCR confidence (0-100) of the source text span; null if unknown (e.g. PDF text layer). */
    @Column(name = "ocr_confidence", updatable = false)
    private Double ocrConfidence;

    /** Confidence reported by the extractor (0-1). NOT a clinical verification signal. */
    @Column(name = "extractor_confidence", updatable = false)
    private Double extractorConfidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "grounding_status", length = 30, nullable = false, updatable = false)
    private GroundingStatus groundingStatus;

    @Column(name = "grounding_detail", length = 500, updatable = false)
    private String groundingDetail;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private FactStatus status;

    @Column(name = "conflict_group_id", length = 36)
    private String conflictGroupId;

    @Column(name = "extraction_run_id", length = 36, updatable = false)
    private String extractionRunId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 64, nullable = false, updatable = false)
    private String createdBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
