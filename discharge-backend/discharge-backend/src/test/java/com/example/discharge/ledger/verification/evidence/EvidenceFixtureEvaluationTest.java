package com.example.discharge.ledger.verification.evidence;

import static com.example.discharge.ledger.verification.evidence.EvidenceTestSupport.ruleSet;
import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.verification.domain.EvidenceState;
import com.example.discharge.ledger.verification.domain.SupportState;
import com.example.discharge.ledger.verification.eval.EvalCase;
import com.example.discharge.ledger.verification.eval.EvalCase.ExpectedFinding;
import com.example.discharge.ledger.verification.eval.SyntheticCaseGenerator;
import com.example.discharge.ledger.verification.rules.RuleSetResult;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceStateDeriver;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Runs the Module 2A synthetic cases through the Module 2B rules and compares the result with the case oracles,
 * and records the B0 (Module 1 grounding only) versus B2 (Module 2B evidence verification) comparison.
 *
 * IMPORTANT: seven hand-built synthetic cases are a regression and demonstration set, NOT an accuracy
 * evaluation. No precision/recall figure may be reported from them. The scorer below exists so that the later
 * evaluation (EVAL phase, many generated cases) uses exactly the same counting.
 */
class EvidenceFixtureEvaluationTest {

    static List<EvalCase> cases() {
        return new SyntheticCaseGenerator(20260101L).generate();
    }

    private static boolean isEvidenceRule(String ruleId) {
        return ruleId.startsWith("E");
    }

    private static RuleSetResult evaluate(EvalCase c) {
        FixtureSnapshots.Converted s = FixtureSnapshots.convert(c);
        return ruleSet().evaluate(c.caseId(), s.facts(), s.pages());
    }

    @Test
    void evidenceFindingsEqualTheOracleForEveryCase() {
        for (EvalCase c : cases()) {
            RuleSetResult r = evaluate(c);
            Set<String> expected = new TreeSet<>();
            for (ExpectedFinding e : c.expected().findings()) {
                if (isEvidenceRule(e.ruleId())) {
                    expected.add(e.ruleId() + "|" + e.findingType() + "|" + e.severity() + "|" + e.primaryFactKey());
                }
            }
            Set<String> actual = new TreeSet<>();
            r.findings().forEach(f -> actual.add(f.ruleId() + "|" + f.type() + "|" + f.severity() + "|" + f.primaryFact().factId()));
            assertEquals(expected, actual, c.scenario());
            // Module 2B must not produce any medication/semantic finding (those arrive in 2C / 2D)
            assertTrue(r.findings().stream().allMatch(f -> isEvidenceRule(f.ruleId())), c.scenario());
        }
    }

    @Test
    void mustNotReportListsAreRespected() {
        for (EvalCase c : cases()) {
            RuleSetResult r = evaluate(c);
            for (var forbidden : c.expected().mustNotReport()) {
                for (var f : r.findings()) {
                    if (f.type().name().equals(forbidden.findingType())) {
                        assertFalse(forbidden.factKeys().contains(f.primaryFact().factId()),
                                c.scenario() + ": " + f.type() + " must not be reported for " + f.primaryFact().factId());
                    }
                }
            }
        }
    }

    @Test
    void evidenceAndSupportStatesEqualTheOracle() {
        for (EvalCase c : cases()) {
            FixtureSnapshots.Converted s = FixtureSnapshots.convert(c);
            RuleSetResult r = ruleSet().evaluate(c.caseId(), s.facts(), s.pages());
            for (var expected : c.expected().factStates()) {
                var fact = s.facts().stream().filter(f -> f.factId().equals(expected.factKey())).findFirst().orElseThrow();
                var page = s.pages().stream().filter(p -> p.documentId().equals(fact.evidence().documentId())
                        && p.pageNo() == fact.evidence().pageNo()).findFirst().orElse(null);
                var derived = EvidenceStateDeriver.derive(fact, page, EvidenceRuleConfig.defaults(),
                        r.outcomes().stream().filter(o -> fact.factId().equals(o.factId())).toList());
                assertEquals(EvidenceState.valueOf(expected.evidenceState()), derived.evidenceState(), c.scenario() + "/" + expected.factKey());
                assertEquals(SupportState.valueOf(expected.supportState()), derived.supportState(), c.scenario() + "/" + expected.factKey());
            }
        }
    }

    @Test
    void nonEnglishCaseIsNeverPassedAlwaysNotAssessed() {
        EvalCase c = cases().stream().filter(x -> x.scenario().equals("non-english-not-assessed")).findFirst().orElseThrow();
        RuleSetResult r = evaluate(c);
        assertTrue(r.findings().isEmpty());
        r.outcomes().stream().filter(o -> List.of("E03", "E04").contains(o.ruleId()))
                .forEach(o -> assertEquals("unsupported_language", o.reason()));
    }

    // ------------------------------------------------------------------ B0 versus B2

    /** Fact-level confusion counts against the oracle ("this fact has an evidence problem"). */
    record Tally(int tp, int fp, int fn, int tn) {}

    record Comparison(Tally b0, Tally b2, List<String> b0Missed, List<String> b2Missed, List<String> b2FalseAlarms) {}

    static Comparison compare(List<EvalCase> cases) {
        int[] b0 = new int[4];
        int[] b2 = new int[4];
        List<String> b0Missed = new ArrayList<>();
        List<String> b2Missed = new ArrayList<>();
        List<String> b2False = new ArrayList<>();
        for (EvalCase c : cases) {
            RuleSetResult r = evaluate(c);
            Set<String> truth = new TreeSet<>();
            c.expected().findings().stream().filter(e -> isEvidenceRule(e.ruleId())).forEach(e -> truth.add(e.primaryFactKey()));
            Set<String> b2Flagged = new TreeSet<>();
            r.findings().forEach(f -> b2Flagged.add(f.primaryFact().factId()));
            for (EvalCase.EvalFact f : c.facts()) {
                boolean positive = truth.contains(f.key());
                String status = c.expected().module1Baseline().groundingStatus().get(f.key());
                boolean b0Flagged = !("GROUNDED".equals(status) || "GROUNDED_NORMALIZED".equals(status));
                count(b0, positive, b0Flagged);
                count(b2, positive, b2Flagged.contains(f.key()));
                String id = c.scenario() + "/" + f.key();
                if (positive && !b0Flagged) b0Missed.add(id);
                if (positive && !b2Flagged.contains(f.key())) b2Missed.add(id);
                if (!positive && b2Flagged.contains(f.key())) b2False.add(id);
            }
        }
        return new Comparison(new Tally(b0[0], b0[1], b0[2], b0[3]), new Tally(b2[0], b2[1], b2[2], b2[3]), b0Missed, b2Missed, b2False);
    }

    private static void count(int[] t, boolean positive, boolean flagged) {
        if (positive && flagged) t[0]++;
        else if (!positive && flagged) t[1]++;
        else if (positive) t[2]++;
        else t[3]++;
    }

    @Test
    void b0MissesWhatB2Finds_onTheSyntheticDemonstrationSet() {
        Comparison cmp = compare(cases());
        // this is a regression/demonstration over hand-built cases, not an accuracy claim
        System.out.println("B0 (Module 1 grounding only): " + cmp.b0() + " missed=" + cmp.b0Missed());
        System.out.println("B2 (Module 2B evidence rules): " + cmp.b2() + " missed=" + cmp.b2Missed() + " false alarms=" + cmp.b2FalseAlarms());
        assertEquals(List.of("negation-dropped/allergy", "substring-trap-dose/dose"), cmp.b0Missed().stream().sorted().toList());
        assertTrue(cmp.b2Missed().isEmpty());
        assertTrue(cmp.b2FalseAlarms().isEmpty());
        assertEquals(2, cmp.b2().tp());
        assertEquals(0, cmp.b0().tp());
    }
}
