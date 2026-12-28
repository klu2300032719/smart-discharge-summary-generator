package com.example.discharge.ledger.web.dto;

import com.example.discharge.ledger.domain.PatientCase;
import java.time.Instant;
import java.util.List;

public final class CaseDtos {

    private CaseDtos() {}

    /** The identifier is used once to derive the pseudonym and is never stored or returned. */
    public record CreateCaseRequest(String patientIdentifier, String language) {}

    public record CaseResponse(String caseId, String pseudonymId, String language, String status,
                               Instant createdAt, String createdBy) {
        public static CaseResponse of(PatientCase c) {
            return new CaseResponse(c.getId(), c.getPseudonymId(), c.getLanguage(), c.getStatus().name(),
                    c.getCreatedAt(), c.getCreatedBy());
        }
    }

    public record CasePage(List<CaseResponse> items, int page, int size, long totalItems, int totalPages) {}
}
