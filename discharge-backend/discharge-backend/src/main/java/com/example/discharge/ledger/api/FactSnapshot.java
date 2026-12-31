package com.example.discharge.ledger.api;

import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import java.util.Objects;

/**
 * Read-only view of one ledger fact, of ANY status (including unverified ones). It is for verification
 * only and must never be shown to patients; patient-facing code uses ApprovedFactsProvider.
 *
 * @param storedGroundingStatus Module 1's own label. It is context for comparison, not a verified result:
 *                              verification must recompute support from the source text.
 */
public record FactSnapshot(String factId, String caseId, FactType factType, String groupId, FactOrigin origin,
                           String extractedValue, String currentValue, FactStatus status, EvidenceSnapshot evidence,
                           GroundingStatus storedGroundingStatus, Double ocrConfidence, Double extractorConfidence,
                           String conflictGroupId, long version) {

    public FactSnapshot {
        Objects.requireNonNull(factId, "factId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(factType, "factType");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(extractedValue, "extractedValue");
        Objects.requireNonNull(currentValue, "currentValue");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(evidence, "evidence");
        Objects.requireNonNull(storedGroundingStatus, "storedGroundingStatus");
    }

    /** true if a clinician changed the value after extraction. */
    public boolean corrected() {
        return !extractedValue.equals(currentValue);
    }

    /**
     * Hash of the clinically relevant content (values, evidence and its location). Status, version and
     * conflict marker are deliberately excluded, so approving a fact does not change its identity, while
     * correcting its value does.
     */
    public String contentHash() {
        return ContentHashes.sha256Hex(factType, groupId, extractedValue, currentValue, evidence.documentId(),
                evidence.pageNo(), evidence.text(), evidence.start(), evidence.end());
    }
}