package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * A finding as produced by a rule, before it is stored. Pure data, no Spring or database types.
 * The explanation is a template plus parameters (no free text), and details are the key machine-readable
 * parameters that, together with the involved facts' content, define the finding's identity.
 */
public record RawFinding(String ruleId, String ruleVersion, FindingType type, FindingSeverity severity,
                         FactSnapshot primaryFact, FactSnapshot comparisonFact, EvidenceSnapshot primaryEvidence,
                         EvidenceSnapshot comparisonEvidence, String explanationTemplate,
                         Map<String, String> explanationParams, Map<String, String> details, boolean reviewRequired) {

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