package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.verification.domain.RuleOutcome;
import java.util.List;

/** Deterministically ordered result of evaluating a whole RuleSet. */
public record RuleSetResult(String rulesetVersion, String configHash, String inputHash,
                            List<RawFinding> findings, List<RuleOutcome> outcomes) {

    public RuleSetResult {
        findings = List.copyOf(findings);
        outcomes = List.copyOf(outcomes);
    }
}