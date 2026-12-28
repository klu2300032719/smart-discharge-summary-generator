package com.example.discharge.ledger.verification.rules.evidence;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleContext;
import com.example.discharge.ledger.verification.rules.RuleResult;
import com.example.discharge.ledger.verification.rules.VerificationRule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Shared skeleton of the evidence rules E01-E07: each rule looks at every fact independently and produces
 * exactly ONE outcome per fact (PASS, FINDING, NOT_APPLICABLE or NOT_ASSESSED with a reason), plus at most one
 * finding. A PASS only means "this rule found no discrepancy in the text", never clinical correctness.
 */
abstract class EvidenceRule implements VerificationRule {

    /** What a rule concluded about one fact. */
    protected record Assessment(RuleOutcomeStatus status, String reason, FindingSpec finding) {}

    protected record FindingSpec(FindingType type, FindingSeverity severity, String template,
                                 Map<String, String> params, Map<String, String> details) {}

    private final String id;
    private final String description;

    protected EvidenceRule(String id, String description) {
        this.id = id;
        this.description = description;
    }

    @Override public final String id() { return id; }

    @Override public String version() { return "1"; }

    @Override public final String description() { return description; }

    protected abstract Assessment assess(FactSnapshot fact, SourcePageSnapshot page, EvidenceLocation location,
                                         EvidenceRuleConfig config);

    @Override
    public final RuleResult evaluate(RuleContext context) {
        EvidenceRuleConfig config = EvidenceRuleConfig.from(context.parameters());
        List<RawFinding> findings = new ArrayList<>();
        List<RuleOutcome> outcomes = new ArrayList<>();
        for (FactSnapshot fact : context.facts()) {
            SourcePageSnapshot page = context.pageOf(fact).orElse(null);
            Assessment a = assess(fact, page, EvidenceLocation.locate(fact, page, config), config);
            outcomes.add(new RuleOutcome(id, version(), fact.factId(), a.status(), a.reason()));
            if (a.finding() != null) {
                FindingSpec s = a.finding();
                findings.add(new RawFinding(id, version(), s.type(), s.severity(), fact, null, fact.evidence(), null,
                        s.template(), s.params(), s.details(), s.severity().requiresReview()));
            }
        }
        return new RuleResult(findings, outcomes);
    }

    // ---- assessment builders

    protected static Assessment pass(String how) {
        return new Assessment(RuleOutcomeStatus.PASS, how, null);
    }

    protected static Assessment notApplicable(String reason) {
        return new Assessment(RuleOutcomeStatus.NOT_APPLICABLE, reason, null);
    }

    protected static Assessment notAssessed(String reason) {
        return new Assessment(RuleOutcomeStatus.NOT_ASSESSED, reason, null);
    }

    protected static Assessment finding(String code, FindingType type, FindingSeverity severity, String template,
                                        Map<String, String> params, Map<String, String> details) {
        return new Assessment(RuleOutcomeStatus.FINDING, code, new FindingSpec(type, severity, template, params, details));
    }

    /**
     * Conditions every value-based rule (E03, E04, E05) needs. Returns the NOT_ASSESSED outcome to use, or empty
     * if the rule may proceed. The language gate is the only place English-only is decided.
     */
    protected static Optional<Assessment> valueCheckPrerequisites(SourcePageSnapshot page, EvidenceLocation location) {
        if (location.kind() == EvidenceLocation.Kind.NO_TEXT) return Optional.of(notAssessed("evidence_missing"));
        if (location.kind() == EvidenceLocation.Kind.NO_PAGE) return Optional.of(notAssessed("source_page_missing"));
        if (!page.englishOnly()) return Optional.of(notAssessed("unsupported_language"));
        if (!location.textExists()) return Optional.of(notAssessed("evidence_not_in_source"));
        return Optional.empty();
    }

    /** Sorted details map (stable fingerprints and JSON). Null values are skipped. */
    protected static Map<String, String> details(String... keyValues) {
        Map<String, String> m = new TreeMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) m.put(keyValues[i], keyValues[i + 1]);
        }
        return m;
    }
}
