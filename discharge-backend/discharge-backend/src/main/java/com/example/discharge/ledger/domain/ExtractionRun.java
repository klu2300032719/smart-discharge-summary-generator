package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One execution of a fact extractor over a document. Keeps the raw model response for reproducibility. */
@Entity
@Table(name = "extraction_run")
@Getter
@Setter
@NoArgsConstructor
public class ExtractionRun {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "case_id", length = 36, nullable = false, updatable = false)
    private String caseId;

    @Column(name = "document_id", length = 36, nullable = false, updatable = false)
    private String documentId;

    @Column(name = "extractor", length = 50, nullable = false, updatable = false)
    private String extractor;

    @Column(name = "model", length = 100, updatable = false)
    private String model;

    @Column(name = "prompt_version", length = 50, updatable = false)
    private String promptVersion;

    @Column(name = "schema_version", length = 50, updatable = false)
    private String schemaVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private RunStatus status;

    @Column(name = "raw_response")
    private String rawResponse;

    @Column(name = "error_message", length = 2000)
    private String errorMessage;

    @Column(name = "facts_created", nullable = false)
    private int factsCreated;

    @Column(name = "facts_flagged", nullable = false)
    private int factsFlagged;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "requested_by", length = 64, nullable = false, updatable = false)
    private String requestedBy;
}
