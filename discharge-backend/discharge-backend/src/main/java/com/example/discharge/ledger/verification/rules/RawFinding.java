package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * A finding as produced by a rule, before it is stored. Pure data, no Spring or database types.
 * The explanation is a template plus parameters (no free text), and details are the key machine-readable
parameters that, together with the involved facts' content, define the finding's identity.
 *
 * <p>{@code dependencyFactIds} lists EVERY fact the finding was computed from, beyond the primary and comparison
 * fact (for example the medication-name facts used for pairing, or the sibling facts of an entry). If any of them
 * changes while a run is in progress, the finding is outdated and must not be persisted. It does not take part in the
 * fingerprint. Rules that depend on nothing else (E01-E07) leave it empty.
 */
public record RawFinding(String ruleId, String ruleVersion, FindingType type, FindingSeverity severity,
                         FactSnapshot primaryFact, FactSnapshot comparisonFact, EvidenceSnapshot primaryEvidence,
                         EvidenceSnapshot comparisonEvidence, String explanationTemplate,
                         Map<String, String> explanationParams, Map<String, String> details, boolean reviewRequired,
                         Set<String> dependencyFactIds) {

    /** Finding without extra dependencies (primary and comparison fact only). */
    public RawFinding(String ruleId, String ruleVersion, FindingType type, FindingSeverity severity,
                      FactSnapshot primaryFact, FactSnapshot comparisonFact, EvidenceSnapshot primaryEvidence,
                      EvidenceSnapshot comparisonEvidence, String explanationTemplate,
                      Map<String, String> explanationParams, Map<String, String> details, boolean reviewRequired) {
        this(ruleId, ruleVersion, type, severity, primaryFact, comparisonFact, primaryEvidence, comparisonEvidence,
                explanationTemplate, explanationParams, details, reviewRequired, Set.of());
    }

    public RawFinding {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(ruleVersion, "ruleVersion");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(primaryFact, "primaryFact");
        Objects.requireNonNull(primaryEvidence, "primaryEvidence");
        if (explanationTemplate == null || explanationTemplate.isBlank()) {
            throw new IllegalArgumentException("explanationTemplate is required");
        }
        if (severity.requiresReview() && !reviewRequired) {
            throw new IllegalArgumentException("severity " + severity + " requires clinician review");
        }
        explanationParams = Map.copyOf(explanationParams == null ? Map.of() : explanationParams);
        details = Map.copyOf(details == null ? Map.of() : details);
        dependencyFactIds = Set.copyOf(dependencyFactIds == null ? Set.of() : dependencyFactIds);
    }

    /** Every fact this finding depends on: primary, comparison and the declared extra dependencies. */
    public Set<String> allDependencyFactIds() {
        Set<String> all = new java.util.TreeSet<>(dependencyFactIds);
        all.add(primaryFact.factId());
        if (comparisonFact != null) all.add(comparisonFact.factId());
        return all;
    }

    /**
     * Stable identity: same rule, same involved facts with the same content, same key parameters. It does
     * not depend on fact status or version, so approving a fact does not re-raise a dismissed finding, but
     * correcting a value does produce a new identity.
     */
    public String fingerprint() {
        Map<String, String> sorted = new TreeMap<>(details);
        return ContentHashes.sha256Hex(ruleId, ruleVersion, type, primaryFact.contentHash(),
                comparisonFact == null ? null : comparisonFact.contentHash(), sorted);
    }
}