package com.example.discharge.ledger.verification.eval;

import java.util.List;
import java.util.Map;

/**
 * One synthetic verification test case (format version 1.0, see tools/verification-eval/docs/case-format.md).
 * Everything in it is synthetic. "expected" is the hypothesis of the oracle, not a clinical statement, and
 * severities are provisional until reviewed by a qualified clinician.
 */
public record EvalCase(String formatVersion, String caseId, long seed, boolean synthetic, String category,
                       String scenario, String description, List<EvalDocument> documents, List<EvalFact> facts,
                       Expected expected) {

    public record EvalDocument(String documentId, String documentType, String language, List<EvalPage> pages) {}

    public record EvalPage(int pageNo, String text) {}

    public record EvalFact(String key, String factType, String groupKey, String extractedValue, String currentValue,
                           String status, String origin, String documentId, int pageNo, String evidenceText,
                           Integer evidenceStart, Integer evidenceEnd) {}

    /**
     * @param findings         findings a correct engine must report (rule ids follow the design document)
     * @param mustNotReport    finding types that must NOT be reported for the listed facts (false-positive traps)
     * @param factStates       expected per-fact evidence/support state
     * @param module1Baseline  what Module 1 is documented to do with this case (verified by a test), kept for
     *                         baseline comparison and left unchanged on purpose
     */
    public record Expected(boolean severityProvisional, List<ExpectedFinding> findings,
                           List<ForbiddenFinding> mustNotReport, List<ExpectedFactState> factStates,
                           Baseline module1Baseline, String notes) {}

    public record ExpectedFinding(String ruleId, String findingType, String severity, String primaryFactKey,
                                  String comparisonFactKey, boolean reviewRequired) {}

    public record ForbiddenFinding(String findingType, List<String> factKeys, String reason) {}

    public record ExpectedFactState(String factKey, String evidenceState, String supportState) {}

    /** groundingStatus: GroundingVerifier result per fact key; conflictFlagged: ConflictService would flag the dose pair. */
    public record Baseline(Map<String, String> groundingStatus, Boolean conflictFlagged) {}
}