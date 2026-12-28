package com.example.discharge.ledger.web.dto;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactRevision;
import java.time.Instant;
import java.util.List;

public final class FactDtos {

    private FactDtos() {}

    public record FactResponse(String factId, String caseId, String factType, String groupId, String origin,
                               String extractedValue, String currentValue, boolean corrected,
                               String documentId, int pageNo, String evidenceText, Integer evidenceStart,
                               Integer evidenceEnd, Double ocrConfidence, Double extractorConfidence,
                               String groundingStatus, String groundingDetail, String status,
                               String conflictGroupId, String extractionRunId, Instant createdAt,
                               String createdBy, Instant updatedAt, long version) {
        public static FactResponse of(ClinicalFact f) {
            return new FactResponse(f.getId(), f.getCaseId(), f.getFactType().name(), f.getGroupId(),
                    f.getOrigin().name(), f.getExtractedValue(), f.getCurrentValue(),
                    !f.getExtractedValue().equals(f.getCurrentValue()), f.getDocumentId(), f.getPageNo(),
                    f.getEvidenceText(), f.getEvidenceStart(), f.getEvidenceEnd(), f.getOcrConfidence(),
                    f.getExtractorConfidence(), f.getGroundingStatus().name(), f.getGroundingDetail(),
                    f.getStatus().name(), f.getConflictGroupId(), f.getExtractionRunId(), f.getCreatedAt(),
                    f.getCreatedBy(), f.getUpdatedAt(), f.getVersion());
        }
    }

    public record RevisionResponse(int revisionNo, String action, String oldValue, String newValue,
                                   String oldStatus, String newStatus, String actorId, String actorRole,
                                   String reason, Instant createdAt, String prevHash, String hash) {
        public static RevisionResponse of(FactRevision r) {
            return new RevisionResponse(r.getRevisionNo(), r.getAction().name(), r.getOldValue(), r.getNewValue(),
                    r.getOldStatus() == null ? null : r.getOldStatus().name(), r.getNewStatus().name(),
                    r.getActorId(), r.getActorRole().name(), r.getReason(), r.getCreatedAt(), r.getPrevHash(),
                    r.getHash());
        }
    }

    public record FactDetail(FactResponse fact, List<RevisionResponse> revisions, boolean revisionChainValid) {}

    /** expectedVersion is the version the caller last saw (optimistic locking). */
    public record ReviewRequest(Long expectedVersion, String reason) {}

    public record CorrectRequest(Long expectedVersion, String newValue, String reason) {}

    public record ManualFactRequest(String documentId, Integer pageNo, String factType, String groupId,
                                    String value, String evidence) {}
}