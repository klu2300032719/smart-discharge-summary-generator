package com.example.discharge.ledger.verification.rules.evidence;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.verification.domain.EvidenceState;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.domain.SupportState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the rule outcomes of one fact into the two verifiable levels of the epistemic model:
 *  - EvidenceState (L1): does the quoted evidence really exist on the source page?
 *  - SupportState (L2): does that evidence textually support the value?
 * Level 3 (clinical correctness) is never derived: it is always NOT_ASSESSED.
 *
 * Support precedence (strongest statement first):
 *  UNSUPPORTED     evidence does not exist, or E03/E04/E05 reported a finding
 *  NOT_ASSESSED    a value rule (E03/E04/E05) could not assess (language, unparseable value, ambiguous negation ...)
 *                  or the value itself was never checked
 *  AMBIGUOUS       E06 found the quote more than once on the page
 *  TEXTUALLY_SUPPORTED  evidence exists, the value check passed, no assertion mismatch and the quote is unique
 * E07 (weak grounding) describes the quality of the evidence and does not change the support state.
 * TEXTUALLY_SUPPORTED means "the text says so", not "this is clinically right".
 */
public final class EvidenceStateDeriver {

    private EvidenceStateDeriver() {}

    public record Derived(EvidenceState evidenceState, SupportState supportState) {}

    public static Derived derive(FactSnapshot fact, SourcePageSnapshot page, EvidenceRuleConfig config,
                                 List<RuleOutcome> outcomesOfFact) {
        EvidenceLocation loc = EvidenceLocation.locate(fact, page, config);
        EvidenceState evidence = loc.textExists() ? EvidenceState.EXISTS : EvidenceState.NONE;
        if (evidence == EvidenceState.NONE) return new Derived(evidence, SupportState.UNSUPPORTED);

        Map<String, RuleOutcomeStatus> byRule = new HashMap<>();
        for (RuleOutcome o : outcomesOfFact) byRule.put(o.ruleId(), o.status());

        boolean unsupported = false;
        boolean notAssessed = false;
        for (String id : List.of("E03", "E04", "E05")) {
            RuleOutcomeStatus s = byRule.get(id);
            if (s == RuleOutcomeStatus.FINDING) unsupported = true;
            else if (s == null || s == RuleOutcomeStatus.NOT_ASSESSED) notAssessed = true;
        }
        if (unsupported) return new Derived(evidence, SupportState.UNSUPPORTED);
        boolean valueChecked = byRule.get("E03") == RuleOutcomeStatus.PASS || byRule.get("E05") == RuleOutcomeStatus.PASS;
        if (notAssessed || !valueChecked) return new Derived(evidence, SupportState.NOT_ASSESSED);
        if (byRule.get("E06") == RuleOutcomeStatus.FINDING) return new Derived(evidence, SupportState.AMBIGUOUS);
        return new Derived(evidence, SupportState.TEXTUALLY_SUPPORTED);
    }
}
