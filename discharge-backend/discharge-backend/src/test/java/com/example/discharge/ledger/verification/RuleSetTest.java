package com.example.discharge.ledger.verification;

import static com.example.discharge.ledger.verification.VerificationFixtures.fact;
import static com.example.discharge.ledger.verification.VerificationFixtures.page;
import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.rules.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The engine contract, exercised with trivial stub rules (no real verification rule exists in 2A). */
class RuleSetTest {

    static final SourcePageSnapshot PAGE = page(1, "Tab Paracetamol 500 mg twice daily", "eng");
    static final FactSnapshot DOSE = fact("f-b", FactType.DOSE, "500 mg", PAGE, "Tab Paracetamol 500 mg");
    static final FactSnapshot FREQ = fact("f-a", FactType.FREQUENCY, "twice daily", PAGE, "twice daily");

    /** Reports a LOW finding on every dose fact and NOT_ASSESSED for everything else. */
    static class StubRule implements VerificationRule {
        final String id;
        final String version;
        StubRule(String id, String version) { this.id = id; this.version = version; }
        public String id() { return id; }
        public String version() { return version; }
        public String description() { return "stub"; }
        public RuleResult evaluate(RuleContext ctx) {
            List<RawFinding> findings = new ArrayList<>();
            List<RuleOutcome> outcomes = new ArrayList<>();
            for (FactSnapshot f : ctx.facts()) {
                if (f.factType() == FactType.DOSE) {
                    findings.add(new RawFinding(id, version, FindingType.VALUE_NOT_SUPPORTED, FindingSeverity.LOW, f,
                            null, f.evidence(), null, "stub", Map.of(), Map.of(), false));
                    outcomes.add(new RuleOutcome(id, version, f.factId(), RuleOutcomeStatus.FINDING, null));
                } else {
                    outcomes.add(new RuleOutcome(id, version, f.factId(), RuleOutcomeStatus.NOT_ASSESSED, "stub_not_applicable"));
                }
            }
            return new RuleResult(findings, outcomes);
        }
    }

    private static RuleSet ruleSet(String version, Map<String, String> params, VerificationRule... rules) {
        return new RuleSet(version, List.of(rules), params);
    }

    @Test
    void emptyRuleSetProducesNothingAndClaimsNothing() {
        var result = ruleSet("rs-0", Map.of()).evaluate("case-1", List.of(DOSE), List.of(PAGE));
        assertTrue(result.findings().isEmpty());
        assertTrue(result.outcomes().isEmpty(), "no rule ran, so no PASS is reported");
    }

    @Test
    void evaluationIsDeterministicAndIndependentOfInputOrder() {
        RuleSet rs = ruleSet("rs-1", Map.of("t", "1"), new StubRule("Z1", "1"), new StubRule("A1", "1"));
        var first = rs.evaluate("case-1", List.of(DOSE, FREQ), List.of(PAGE));
        var second = rs.evaluate("case-1", List.of(FREQ, DOSE), List.of(PAGE));
        assertEquals(first, second);
        assertEquals("A1", first.findings().get(0).ruleId());
        assertEquals("A1", first.outcomes().get(0).ruleId());
        assertEquals("f-a", first.outcomes().get(0).factId());
    }

    @Test
    void inputAndConfigHashesTrackWhatTheyDependOn() {
        RuleSet rs = ruleSet("rs-1", Map.of("t", "1"), new StubRule("A1", "1"));
        String base = rs.evaluate("case-1", List.of(DOSE), List.of(PAGE)).inputHash();
        assertEquals(base, rs.evaluate("case-1", List.of(DOSE), List.of(PAGE)).inputHash());

        FactSnapshot other = fact("f-b", FactType.DOSE, "250 mg", PAGE, "Tab Paracetamol 500 mg");
        assertNotEquals(base, rs.evaluate("case-1", List.of(other), List.of(PAGE)).inputHash());
        SourcePageSnapshot changed = page(1, "Tab Paracetamol 650 mg twice daily", "eng");
        assertNotEquals(base, rs.evaluate("case-1", List.of(DOSE), List.of(changed)).inputHash());

        String cfg = rs.configHash();
        assertNotEquals(cfg, ruleSet("rs-1", Map.of("t", "2"), new StubRule("A1", "1")).configHash());
        assertNotEquals(cfg, ruleSet("rs-1", Map.of("t", "1"), new StubRule("A1", "2")).configHash());
        assertNotEquals(cfg, ruleSet("rs-2", Map.of("t", "1"), new StubRule("A1", "1")).configHash());
    }

    @Test
    void duplicateRuleIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ruleSet("rs", Map.of(), new StubRule("A1", "1"), new StubRule("A1", "2")));
    }

    @Test
    void aCrashingRuleFailsTheEvaluationInsteadOfPassing() {
        VerificationRule boom = new StubRule("B1", "1") {
            @Override public RuleResult evaluate(RuleContext ctx) { throw new IllegalStateException("bug"); }
        };
        var ex = assertThrows(RuleExecutionException.class, () -> ruleSet("rs", Map.of(), boom).evaluate("case-1", List.of(DOSE), List.of(PAGE)));
        assertEquals("B1", ex.ruleId());
    }

    @Test
    void aRuleCannotReportFindingsOrOutcomesForAnotherRule() {
        VerificationRule liar = new StubRule("L1", "1") {
            @Override public RuleResult evaluate(RuleContext ctx) {
                return new RuleResult(List.of(new RawFinding("OTHER", "1", FindingType.VALUE_NOT_SUPPORTED, FindingSeverity.LOW,
                        DOSE, null, DOSE.evidence(), null, "t", Map.of(), Map.of(), false)), List.of());
            }
        };
        assertThrows(IllegalStateException.class, () -> ruleSet("rs", Map.of(), liar).evaluate("case-1", List.of(DOSE), List.of(PAGE)));
    }

    @Test
    void contextRejectsFactsOfAnotherCaseAndExposesPages() {
        assertThrows(IllegalArgumentException.class, () -> new RuleContext("other-case", List.of(DOSE), List.of(PAGE), Map.of()));
        var ctx = new RuleContext("case-1", List.of(DOSE), List.of(PAGE), Map.of("p", "v"));
        assertTrue(ctx.pageOf(DOSE).isPresent());
        assertTrue(ctx.page("nope", 1).isEmpty());
        assertEquals("v", ctx.parameter("p").orElseThrow());
        assertEquals(1, ctx.factsOfType(FactType.DOSE).size());
    }

    @Test
    void theFindingsOfTheEngineNeverChangeTheFactsItWasGiven() {
        // snapshots are immutable records: evaluation cannot alter them (compile-time guarantee), and the
        // list handed to the context is copied
        List<FactSnapshot> facts = new ArrayList<>(List.of(DOSE));
        var ctx = new RuleContext("case-1", facts, List.of(PAGE), Map.of());
        facts.add(FREQ);
        assertEquals(1, ctx.facts().size());
        assertThrows(UnsupportedOperationException.class, () -> ctx.facts().add(FREQ));
    }
}