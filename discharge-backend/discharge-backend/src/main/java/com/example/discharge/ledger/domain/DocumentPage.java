package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Verbatim text of one document page as produced by OCR / PDF text extraction. Immutable. */
@Entity
@Table(name = "document_page")
@Getter
@Setter
@NoArgsConstructor
public class DocumentPage {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "document_id", length = 36, nullable = false, updatable = false)
    private String documentId;

    @Column(name = "page_no", nullable = false, updatable = false)
    private int pageNo;

    @Column(name = "ocr_text", nullable = false, updatable = false)
    private String ocrText;

    /** Mean OCR confidence 0-100 (Tesseract scale); null when the text came from a PDF text layer. */
    @Column(name = "ocr_mean_confidence", updatable = false)
    private Double ocrMeanConfidence;

    @Column(name = "ocr_engine", length = 100, nullable = false, updatable = false)
    private String ocrEngine;

    @Column(name = "ocr_languages", length = 50, updatable = false)
    private String ocrLanguages;

    /** JSON array of {start,end,confidence} line spans over ocr_text (offsets are UTF-16 indexes). */
    @Column(name = "line_spans", updatable = false)
    private String lineSpans;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
