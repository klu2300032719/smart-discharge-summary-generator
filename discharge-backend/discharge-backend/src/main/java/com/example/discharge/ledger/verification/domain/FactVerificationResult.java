package com.example.discharge.ledger.verification.domain;

import java.util.List;
import java.util.Objects;

/**
 * Per-fact outcome of one run. Records the three levels separately; clinicalValidation is always
 * NOT_ASSESSED, because text verification cannot establish clinical correctness.
 */
public record FactVerificationResult(String id, String runId, String factId, long factVersion,
                                     EvidenceState evidenceState, SupportState supportState,
                                     ClinicalValidationState clinicalValidationState,
                                     List<RuleOutcome> ruleOutcomes, String inputHash) {

    public FactVerificationResult {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(factId, "factId");
        Objects.requireNonNull(evidenceState, "evidenceState");
        Objects.requireNonNull(supportState, "supportState");
        Objects.requireNonNull(clinicalValidationState, "clinicalValidationState");
        if (supportState == SupportState.TEXTUALLY_SUPPORTED && evidenceState != EvidenceState.EXISTS) {
            throw new IllegalArgumentException("a value cannot be supported by evidence that does not exist");
        }
        ruleOutcomes = List.copyOf(ruleOutcomes == null ? List.of() : ruleOutcomes);
    }
}