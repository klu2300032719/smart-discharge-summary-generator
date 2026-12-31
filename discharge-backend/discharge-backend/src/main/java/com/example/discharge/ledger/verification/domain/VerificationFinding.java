package com.example.discharge.ledger.verification.domain;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable snapshot of a finding. Evidence is copied in (never referenced live) so the finding remains
 * explainable even if other data changes. Explanations are templates plus parameters, never free-form
 * model text, and never assert clinical danger.
 */
public record VerificationFinding(String id, String runId, String caseId, String ruleId, String ruleVersion,
                                  FindingType findingType, FindingSeverity severity, FindingStatus status,
                                  boolean reviewRequired, String primaryFactId, String comparisonFactId,
                                  EvidenceSnapshot primaryEvidence, EvidenceSnapshot comparisonEvidence,
                                  String explanationTemplate, Map<String, String> explanationParams,
                                  Map<String, String> details, String fingerprint, long version, Instant createdAt,
                                  Set<String> dependencyFactIds) {

    /** Finding without extra dependency facts. */
    public VerificationFinding(String id, String runId, String caseId, String ruleId, String ruleVersion,
                               FindingType findingType, FindingSeverity severity, FindingStatus status,
                               boolean reviewRequired, String primaryFactId, String comparisonFactId,
                               EvidenceSnapshot primaryEvidence, EvidenceSnapshot comparisonEvidence,
                               String explanationTemplate, Map<String, String> explanationParams,
                               Map<String, String> details, String fingerprint, long version, Instant createdAt) {
        this(id, runId, caseId, ruleId, ruleVersion, findingType, severity, status, reviewRequired, primaryFactId,
                comparisonFactId, primaryEvidence, comparisonEvidence, explanationTemplate, explanationParams, details,
                fingerprint, version, createdAt, Set.of());
    }

    public VerificationFinding {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(ruleVersion, "ruleVersion");
        Objects.requireNonNull(findingType, "findingType");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(primaryFactId, "primaryFactId");
        Objects.requireNonNull(primaryEvidence, "primaryEvidence");
        Objects.requireNonNull(explanationTemplate, "explanationTemplate");
        Objects.requireNonNull(fingerprint, "fingerprint");
        Objects.requireNonNull(createdAt, "createdAt");
        if (severity.requiresReview() && !reviewRequired) {
            throw new IllegalArgumentException("findings of severity " + severity + " require clinician review");
        }
        explanationParams = Map.copyOf(explanationParams == null ? Map.of() : explanationParams);
        details = Map.copyOf(details == null ? Map.of() : details);
        dependencyFactIds = Set.copyOf(dependencyFactIds == null ? Set.of() : dependencyFactIds);
    }

    /** Primary, comparison and extra dependency facts: the finding is outdated if any of them changed. */
    public Set<String> allDependencyFactIds() {
        Set<String> all = new java.util.TreeSet<>(dependencyFactIds);
        all.add(primaryFactId);
        if (comparisonFactId != null) all.add(comparisonFactId);
        return all;
    }

    /** true if this finding should hold approval/release (not enforced anywhere yet). */
    public boolean holdsRelease() {
        return severity.holdsRelease() && status.active();
    }
}