package com.example.discharge.ledger.web.dto;

import com.example.discharge.ledger.domain.ExtractionRun;
import java.time.Instant;

public final class ExtractionDtos {

    private ExtractionDtos() {}

    /** Run metadata for research reproducibility. The raw model response is deliberately not included. */
    public record RunResponse(String id, String caseId, String documentId, String extractor, String model,
                              String promptVersion, String schemaVersion, String status, int factsCreated,
                              int factsFlagged, String errorMessage, Instant startedAt, Instant finishedAt,
                              Long durationMs, String requestedBy) {
        public static RunResponse of(ExtractionRun r) {
            return new RunResponse(r.getId(), r.getCaseId(), r.getDocumentId(), r.getExtractor(), r.getModel(),
                    r.getPromptVersion(), r.getSchemaVersion(), r.getStatus().name(), r.getFactsCreated(),
                    r.getFactsFlagged(), r.getErrorMessage(), r.getStartedAt(), r.getFinishedAt(),
                    r.getDurationMs(), r.getRequestedBy());
        }
    }
}