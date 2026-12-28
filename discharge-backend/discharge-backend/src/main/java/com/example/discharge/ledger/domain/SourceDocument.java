package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A registered source document (prescription, note, ...). The stored bytes are never modified. */
@Entity
@Table(name = "source_document")
@Getter
@Setter
@NoArgsConstructor
public class SourceDocument {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "case_id", length = 36, nullable = false, updatable = false)
    private String caseId;

    @Column(name = "original_file_name", length = 255, updatable = false)
    private String originalFileName;

    @Column(name = "media_type", length = 100, nullable = false, updatable = false)
    private String mediaType;

    @Column(name = "sha256", length = 64, nullable = false, updatable = false)
    private String sha256;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "storage_uri", length = 1000, nullable = false, updatable = false)
    private String storageUri;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", length = 30, nullable = false, updatable = false)
    private DocumentType documentType;

    @Column(name = "page_count")
    private Integer pageCount;

    @Column(name = "ocr_engine", length = 100)
    private String ocrEngine;

    @Column(name = "ocr_languages", length = 50)
    private String ocrLanguages;

    @Enumerated(EnumType.STRING)
    @Column(name = "ocr_status", length = 20, nullable = false)
    private OcrStatus ocrStatus;

    @Column(name = "ocr_error", length = 2000)
    private String ocrError;

    /** Uploader's declaration that the document is synthetic (required before any external LLM use). */
    @Column(name = "declared_synthetic", nullable = false, updatable = false)
    private boolean declaredSynthetic;

    @Column(name = "registered_at", nullable = false, updatable = false)
    private Instant registeredAt;

    @Column(name = "registered_by", length = 64, nullable = false, updatable = false)
    private String registeredBy;
}
