package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.verification.domain.RuleOutcome;
import java.util.List;

/** Findings and per-fact outcomes of one rule evaluation. */
public record RuleResult(List<RawFinding> findings, List<RuleOutcome> outcomes) {

    public RuleResult {
        findings = List.copyOf(findings == null ? List.of() : findings);
        outcomes = List.copyOf(outcomes == null ? List.of() : outcomes);
    }

    public static RuleResult none() {
        return new RuleResult(List.of(), List.of());
    }
}