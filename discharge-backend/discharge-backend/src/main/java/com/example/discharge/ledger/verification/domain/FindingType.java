package com.example.discharge.ledger.verification.domain;

/**
 * Kinds of finding the engine can report. This is a vocabulary only; the rules that produce them arrive in
 * later phases (2B evidence, 2C medication, 2D semantic). Names describe what was observed in the TEXT.
 * None of them asserts clinical danger or clinical correctness.
 */
public enum FindingType {
    // evidence
    EVIDENCE_MISSING, EVIDENCE_NOT_IN_SOURCE, VALUE_NOT_SUPPORTED, ASSERTION_MISMATCH, CORRECTION_UNSUPPORTED,
    EVIDENCE_AMBIGUOUS, WEAK_GROUNDING,
    // medication
    MEDICATION_NAME_VARIANT, DOSE_MISMATCH, FREQUENCY_MISMATCH, DURATION_MISMATCH, UNIT_ISSUE, ROUTE_MISMATCH,
    INCOMPLETE_MEDICATION_ENTRY, UNEXTRACTED_CANDIDATE, DUPLICATE_ENTRY,
    // semantic
    NEGATION_CONFLICT, CONTRADICTORY_INSTRUCTION, FOLLOWUP_CONFLICT, UNEXTRACTED_SAFETY_STATEMENT,
    SOURCE_FACT_DIFFERENCE
}