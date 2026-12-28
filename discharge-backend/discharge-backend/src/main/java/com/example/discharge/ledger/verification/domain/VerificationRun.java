package com.example.discharge.ledger.verification.domain;

import java.time.Instant;
import java.util.Objects;

/** Immutable description of one verification run (persistence arrives with the V2 migration). */
public record VerificationRun(String id, String caseId, VerificationScope scope, String documentId, String factId,
                              VerificationTriggerType triggerType, String rulesetVersion, String engineVersion,
                              String configHash, String inputHash, VerificationRunStatus status, int findingsCreated,
                              Instant startedAt, Instant finishedAt, String requestedBy, String errorMessage) {

    public VerificationRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(triggerType, "triggerType");
        Objects.requireNonNull(rulesetVersion, "rulesetVersion");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(requestedBy, "requestedBy");
        if (scope == VerificationScope.DOCUMENT && documentId == null) throw new IllegalArgumentException("documentId required");
        if (scope == VerificationScope.FACT && factId == null) throw new IllegalArgumentException("factId required");
        if (status != VerificationRunStatus.RUNNING && finishedAt == null) throw new IllegalArgumentException("finishedAt required");
        if (status == VerificationRunStatus.FAILED && (errorMessage == null || errorMessage.isBlank())) {
            throw new IllegalArgumentException("a failed run needs an error message");
        }
        if (findingsCreated < 0) throw new IllegalArgumentException("findingsCreated < 0");
    }
}