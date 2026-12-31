package com.example.discharge.ledger.api;

import com.example.discharge.ledger.domain.DocumentType;
import java.util.Objects;

/**
 * Immutable view of one stored OCR/text page. Deliberately carries NO date or upload order: document
 * chronology is unknown in Module 1 and must not be inferred.
 *
 * @param ocrLanguages Tesseract language codes used (e.g. "eng", "eng+tel"); null if unknown
 */
public record SourcePageSnapshot(String documentId, String caseId, int pageNo, String text, String contentHash,
                                 Double ocrMeanConfidence, String ocrEngine, String ocrLanguages,
                                 DocumentType documentType) {

    public SourcePageSnapshot {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(documentType, "documentType");
        if (pageNo < 1) throw new IllegalArgumentException("pageNo must be >= 1");
        if (!ContentHashes.sha256Hex(text).equals(contentHash)) {
            throw new IllegalArgumentException("contentHash does not match text");
        }
    }

    public static SourcePageSnapshot of(String documentId, String caseId, int pageNo, String text,
                                        Double ocrMeanConfidence, String ocrEngine, String ocrLanguages,
                                        DocumentType documentType) {
        return new SourcePageSnapshot(documentId, caseId, pageNo, text, ContentHashes.sha256Hex(text),
                ocrMeanConfidence, ocrEngine, ocrLanguages, documentType);
    }

    /**
     * The only language gate: rules may assess a page only if it was read as English alone. Unknown or any
     * other language means "not assessed" until language-specific rules exist.
     */
    public boolean englishOnly() {
        return "eng".equals(ocrLanguages);
    }
}