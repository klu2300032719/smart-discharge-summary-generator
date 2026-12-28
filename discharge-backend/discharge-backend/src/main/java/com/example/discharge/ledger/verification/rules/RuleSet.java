package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * A versioned, ordered collection of rules plus their parameters. Evaluating it is deterministic: rules
 * run in id order and results are sorted, so identical input and ruleset always give identical output.
 * Future rule packages (evidence, medication, semantic) are simply combined into one RuleSet.
 */
public final class RuleSet {

    private final String version;
    private final List<VerificationRule> rules;
    private final Map<String, String> parameters;

    public RuleSet(String version, List<VerificationRule> rules, Map<String, String> parameters) {
        this.version = Objects.requireNonNull(version, "version");
        Set<String> seen = new HashSet<>();
        for (VerificationRule r : rules) {
            if (!seen.add(r.id())) throw new IllegalArgumentException("duplicate rule id " + r.id());
        }
        this.rules = rules.stream().sorted(Comparator.comparing(VerificationRule::id)).toList();
        this.parameters = Map.copyOf(parameters == null ? Map.of() : parameters);
    }

    public String version() { return version; }

    public List<VerificationRule> rules() { return rules; }

    /** Identifies version, rule ids and versions, and parameters: part of run reproducibility. */
    public String configHash() {
        String ruleIds = rules.stream().map(r -> r.id() + ":" + r.version()).toList().toString();
        return ContentHashes.sha256Hex(version, ruleIds, new TreeMap<>(parameters));
    }

    public RuleSetResult evaluate(String caseId, List<FactSnapshot> facts, List<SourcePageSnapshot> pages) {
        RuleContext context = new RuleContext(caseId, facts, pages, parameters);
        List<RawFinding> findings = new ArrayList<>();
        List<RuleOutcome> outcomes = new ArrayList<>();
        for (VerificationRule rule : rules) {
            RuleResult result;
            try {
                result = rule.evaluate(context);
            } catch (RuntimeException e) {
                throw new RuleExecutionException(rule.id(), e);
            }
            for (RawFinding f : result.findings()) {
                if (!f.ruleId().equals(rule.id()) || !f.ruleVersion().equals(rule.version())) {
                    throw new IllegalStateException("rule " + rule.id() + " produced a finding for another rule/version");
                }
                findings.add(f);
            }
            for (RuleOutcome o : result.outcomes()) {
                if (!o.ruleId().equals(rule.id()) || !o.ruleVersion().equals(rule.version())) {
                    throw new IllegalStateException("rule " + rule.id() + " produced an outcome for another rule/version");
                }
                outcomes.add(o);
            }
        }
        findings.sort(Comparator.comparing(RawFinding::ruleId).thenComparing(RawFinding::fingerprint));
        outcomes.sort(Comparator.comparing(RuleOutcome::ruleId)
                .thenComparing(o -> o.factId() == null ? "" : o.factId()));
        return new RuleSetResult(version, configHash(), context.inputHash(), findings, outcomes);
    }
}