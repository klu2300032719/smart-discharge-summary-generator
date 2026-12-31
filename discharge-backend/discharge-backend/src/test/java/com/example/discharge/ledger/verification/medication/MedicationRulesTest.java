package com.example.discharge.ledger.verification.medication;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.RuleSetResult;
import com.example.discharge.ledger.verification.rules.VerificationRuleSets;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.medication.MedicationRuleConfig;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Synthetic facts only. Medication rules M01-M07 and M09 (M08 is deferred). */
class MedicationRulesTest {

    private static final String CASE = "case-1";
    private static final RuleSet RULES = VerificationRuleSets.combined(EvidenceRuleConfig.defaults(), MedicationRuleConfig.defaults());

    private static FactSnapshot f(String id, FactType type, String group, String value) {
        return f(id, type, group, value, value, FactStatus.UNVERIFIED);
    }

    private static FactSnapshot f(String id, FactType type, String group, String extracted, String current, FactStatus st) {
        String quote = "evidence " + id;
        EvidenceSnapshot ev = new EvidenceSnapshot("doc-" + id, 1, quote, 0, quote.length(), ContentHashes.sha256Hex("page " + id));
        return new FactSnapshot(id, CASE, type, group, FactOrigin.EXTRACTED, extracted, current, st, ev,
                GroundingStatus.GROUNDED, null, null, null, 1);
    }

    private static RuleSetResult run(List<FactSnapshot> facts) {
        return RULES.evaluate(CASE, facts, List.of());
    }

    private static List<RawFinding> m(RuleSetResult r, String rule) {
        return r.findings().stream().filter(x -> x.ruleId().equals(rule)).toList();
    }

    private static RuleOutcome o(RuleSetResult r, String rule, String fact) {
        return r.outcomes().stream().filter(x -> x.ruleId().equals(rule) && fact.equals(x.factId())).findFirst()
                .orElseThrow(() -> new AssertionError("no outcome " + rule + " / " + fact));
    }

    private static List<FactSnapshot> entry(String g, String name, String dose) {
        return List.of(f(g + "n", FactType.MEDICATION_NAME, g, name), f(g + "d", FactType.DOSE, g, dose));
    }

    private static List<FactSnapshot> concat(List<FactSnapshot>... lists) {
        List<FactSnapshot> all = new ArrayList<>();
        for (List<FactSnapshot> l : lists) all.addAll(l);
        return all;
    }

    private static Set<String> pair(RawFinding x) {
        return Set.of(x.primaryFact().factId(), x.comparisonFact().factId());
    }

    // ------------------------------------------------------------------ M01

    @Test
    void m01ReportsFormattingVariantsOfTheSameNameAsInfoWithoutClaimingEquivalence() {
        RuleSetResult r = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "METFORMIN", "500 mg")));
        List<RawFinding> fs = m(r, "M01");
        assertEquals(1, fs.size());
        RawFinding x = fs.get(0);
        assertEquals(FindingType.MEDICATION_NAME_VARIANT, x.type());
        assertEquals(FindingSeverity.INFO, x.severity());
        assertFalse(x.reviewRequired());
        assertTrue(x.details().get("limitation").contains("no brand/generic"));
        assertEquals("not_inferred", x.details().get("chronology"));
        assertEquals(Set.of("g1n", "g2n"), pair(x));
        assertEquals(RuleOutcomeStatus.FINDING, o(r, "M01", "g1n").status());
    }

    @Test
    void m01IdenticalTextPassesAndDifferentSpellingsAreNotMatched() {
        RuleSetResult same = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Metformin", "500 mg")));
        assertTrue(m(same, "M01").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(same, "M01", "g1n").status());

        RuleSetResult typo = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Metforman", "500 mg")));
        assertTrue(m(typo, "M01").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_APPLICABLE, o(typo, "M01", "g1n").status());
        assertEquals("no_comparison_entry", o(typo, "M01", "g1n").reason());
    }

    // ------------------------------------------------------------------ M02 / M05

    @Test
    void m02FlagsDifferentDosesOfTheSameNameAsHighReview() {
        RuleSetResult r = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Metformin", "850 mg")));
        List<RawFinding> fs = m(r, "M02");
        assertEquals(1, fs.size());
        RawFinding x = fs.get(0);
        assertEquals(FindingType.DOSE_MISMATCH, x.type());
        assertEquals(FindingSeverity.HIGH, x.severity());
        assertTrue(x.reviewRequired());
        assertEquals("g1d", x.primaryFact().factId()); // lower groupId carries no chronological meaning
        assertEquals("g2d", x.comparisonFact().factId());
        assertTrue(m(r, "M05").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_APPLICABLE, o(r, "M05", "g1d").status());
    }

    @Test
    void m05ReportsExactlyEqualDosesInDifferentUnitsAsInfoAndM02Passes() {
        RuleSetResult r = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Metformin", "0.5 g")));
        assertTrue(m(r, "M02").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(r, "M02", "g1d").status());
        assertEquals("equal_after_conversion", o(r, "M02", "g1d").reason());
        List<RawFinding> fs = m(r, "M05");
        assertEquals(1, fs.size());
        assertEquals(FindingType.UNIT_ISSUE, fs.get(0).type());
        assertEquals(FindingSeverity.INFO, fs.get(0).severity());
        assertFalse(fs.get(0).reviewRequired());
    }

    @Test
    void identicalDosesProduceNoDoseFinding() {
        RuleSetResult r = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Metformin", "500 mg")));
        assertTrue(m(r, "M02").isEmpty());
        assertTrue(m(r, "M05").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(r, "M02", "g1d").status());
        assertEquals(RuleOutcomeStatus.PASS, o(r, "M05", "g1d").status());
    }

    @Test
    void unsupportedConversionsAndUnparseableDosesAreNotAssessedNeverMismatches() {
        for (String other : new String[] {"5 mL", "500 mEq", "5-10 mg", "500 mg/5 mL", "some", "1/2 tab"}) {
            RuleSetResult r = run(concat(entry("g1", "Drug", "500 mg"), entry("g2", "Drug", other)));
            assertTrue(m(r, "M02").isEmpty(), other);
            assertTrue(m(r, "M05").isEmpty(), other);
            assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(r, "M02", "g1d").status(), other);
            assertNotNull(o(r, "M02", "g1d").reason(), other);
        }
    }

    // ------------------------------------------------------------------ M03 / M04 / M06

    private static List<FactSnapshot> withAttr(String g, FactType t, String value) {
        return List.of(f(g + "x", t, g, value));
    }

    private static RuleSetResult two(FactType t, String a, String b) {
        return run(concat(entry("g1", "Drug", "5 mg"), withAttr("g1", t, a), entry("g2", "Drug", "5 mg"), withAttr("g2", t, b)));
    }

    @Test
    void m03ComparesAdministrationsPerPeriodOnlyAndStatesTheLimitation() {
        RuleSetResult diff = two(FactType.FREQUENCY, "twice daily", "three times daily");
        List<RawFinding> fs = m(diff, "M03");
        assertEquals(1, fs.size());
        assertEquals(FindingType.FREQUENCY_MISMATCH, fs.get(0).type());
        assertEquals(FindingSeverity.MEDIUM, fs.get(0).severity());
        assertTrue(fs.get(0).reviewRequired());
        assertTrue(fs.get(0).details().get("limitation").contains("dosing times are not compared"));

        RuleSetResult same = two(FactType.FREQUENCY, "every 8 hours", "three times daily");
        assertTrue(m(same, "M03").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(same, "M03", "g1x").status());
        assertEquals("same_administration_rate_timing_not_compared", o(same, "M03", "g1x").reason());
    }

    @Test
    void m03PrnVersusScheduledIsNotAssessed() {
        RuleSetResult r = two(FactType.FREQUENCY, "twice daily", "twice daily as needed");
        assertTrue(m(r, "M03").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(r, "M03", "g1x").status());
        assertEquals("prn_vs_scheduled", o(r, "M03", "g1x").reason());
    }

    @Test
    void m04ComparesExactDurationsAndNeverMixesCalendarMonthsWithDays() {
        RuleSetResult eq = two(FactType.DURATION, "2 weeks", "14 days");
        assertTrue(m(eq, "M04").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(eq, "M04", "g1x").status());

        RuleSetResult diff = two(FactType.DURATION, "5 days", "7 days");
        assertEquals(1, m(diff, "M04").size());
        assertEquals(FindingType.DURATION_MISMATCH, m(diff, "M04").get(0).type());
        assertEquals(FindingSeverity.MEDIUM, m(diff, "M04").get(0).severity());

        RuleSetResult months = two(FactType.DURATION, "1 month", "30 days");
        assertTrue(m(months, "M04").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(months, "M04", "g1x").status());
        assertEquals("calendar_unit_ambiguous", o(months, "M04", "g1x").reason());
    }

    @Test
    void m06ComparesOnlyRecognizedRoutes() {
        RuleSetResult diff = two(FactType.ROUTE, "oral", "IV");
        assertEquals(1, m(diff, "M06").size());
        assertEquals(FindingType.ROUTE_MISMATCH, m(diff, "M06").get(0).type());
        assertEquals(FindingSeverity.HIGH, m(diff, "M06").get(0).severity());
        assertTrue(m(diff, "M06").get(0).reviewRequired());

        RuleSetResult same = two(FactType.ROUTE, "oral", "PO");
        assertTrue(m(same, "M06").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(same, "M06", "g1x").status());

        RuleSetResult unknown = two(FactType.ROUTE, "oral", "via the moon");
        assertTrue(m(unknown, "M06").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(unknown, "M06", "g1x").status());
    }

    // ------------------------------------------------------------------ M07

    @Test
    void m07ReportsMissingRequiredAndDuplicateAttributesForReviewWithoutCorrecting() {
        List<FactSnapshot> facts = List.of(f("a", FactType.MEDICATION_NAME, "g1", "Drug"));
        RuleSetResult r = run(facts);
        RawFinding x = m(r, "M07").get(0);
        assertEquals(FindingType.INCOMPLETE_MEDICATION_ENTRY, x.type());
        assertEquals(FindingSeverity.LOW, x.severity());
        assertTrue(x.reviewRequired());
        assertEquals("a", x.primaryFact().factId());
        assertEquals("dose_missing", x.details().get("issues"));

        RuleSetResult dup = run(List.of(f("a", FactType.MEDICATION_NAME, "g1", "Drug"), f("b", FactType.DOSE, "g1", "5 mg"),
                f("c", FactType.DOSE, "g1", "10 mg")));
        assertTrue(m(dup, "M07").get(0).details().get("issues").contains("dose_duplicate"));
        // facts are never changed
        assertEquals(1, m(dup, "M07").size());
    }

    @Test
    void m07CompleteEntryPassesAndOptionalFieldsAreNotRequiredByDefault() {
        RuleSetResult r = run(entry("g1", "Drug", "5 mg"));
        assertTrue(m(r, "M07").isEmpty());
        assertEquals(RuleOutcomeStatus.PASS, o(r, "M07", "g1n").status());
    }

    @Test
    void m07RequiredFieldsAreConfigurableAndChangeTheConfigHash() {
        MedicationRuleConfig strict = MedicationRuleConfig.from(Map.of(MedicationRuleConfig.REQUIRED_FIELDS,
                "MEDICATION_NAME,DOSE,ROUTE"));
        RuleSet strictRules = VerificationRuleSets.combined(EvidenceRuleConfig.defaults(), strict);
        RuleSetResult r = strictRules.evaluate(CASE, entry("g1", "Drug", "5 mg"), List.of());
        assertEquals("route_missing", m(r, "M07").get(0).details().get("issues"));
        assertNotEquals(RULES.configHash(), strictRules.configHash());
        assertEquals(RULES.configHash(),
                VerificationRuleSets.combined(EvidenceRuleConfig.defaults(), MedicationRuleConfig.defaults()).configHash());
        assertThrows(IllegalArgumentException.class, () -> MedicationRuleConfig.from(Map.of(MedicationRuleConfig.REQUIRED_FIELDS, "FINDING")));
    }

    @Test
    void m07ReportsEachMedicationFactWithoutGroupIdAndNoOtherRuleAssessesIt() {
        RuleSetResult r = run(List.of(f("a", FactType.MEDICATION_NAME, null, "Drug"), f("b", FactType.DOSE, " ", "5 mg")));
        assertEquals(2, m(r, "M07").size());
        for (String id : new String[] {"a", "b"}) {
            assertEquals(RuleOutcomeStatus.FINDING, o(r, "M07", id).status());
        }
        assertEquals("group_id_missing", o(r, "M02", "b").reason());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(r, "M01", "a").status());
    }

    // ------------------------------------------------------------------ M09

    @Test
    void m09FlagsEqualRepeatedEntriesAsLowReviewCandidatesNotErrors() {
        List<FactSnapshot> a = List.of(f("a1", FactType.MEDICATION_NAME, "g1", "Drug"), f("a2", FactType.DOSE, "g1", "5 mg"),
                f("a3", FactType.FREQUENCY, "g1", "twice daily"));
        List<FactSnapshot> b = List.of(f("b1", FactType.MEDICATION_NAME, "g2", "Drug"), f("b2", FactType.DOSE, "g2", "5 mg"),
                f("b3", FactType.FREQUENCY, "g2", "twice daily"));
        RuleSetResult r = run(concat(a, b));
        List<RawFinding> fs = m(r, "M09");
        assertEquals(1, fs.size());
        RawFinding x = fs.get(0);
        assertEquals(FindingType.DUPLICATE_ENTRY, x.type());
        assertEquals(FindingSeverity.LOW, x.severity());
        assertTrue(x.reviewRequired());
        assertTrue(x.details().get("limitation").toLowerCase().contains("intentional"));
        assertEquals("DOSE,FREQUENCY", x.details().get("equalFields"));
    }

    @Test
    void m09DoesNotFlagEntriesThatDifferOrCannotBeCompared() {
        assertTrue(m(run(concat(entry("g1", "Drug", "5 mg"), entry("g2", "Drug", "10 mg"))), "M09").isEmpty());
        RuleSetResult unparsable = run(concat(entry("g1", "Drug", "some"), entry("g2", "Drug", "some")));
        assertTrue(m(unparsable, "M09").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(unparsable, "M09", "g1n").status());
    }

    // ------------------------------------------------------------------ cross-cutting

    @Test
    void rejectedFactsAreExcludedFromAllComparisonsButKeepTheirOutcomes() {
        List<FactSnapshot> facts = concat(entry("g1", "Drug", "5 mg"),
                List.of(f("r1", FactType.MEDICATION_NAME, "g2", "Drug", "Drug", FactStatus.REJECTED),
                        f("r2", FactType.DOSE, "g2", "99 mg", "99 mg", FactStatus.REJECTED)));
        RuleSetResult r = run(facts);
        assertTrue(r.findings().stream().noneMatch(x -> x.ruleId().startsWith("M")));
        assertEquals("fact_rejected", o(r, "M02", "r2").reason());
        assertEquals(RuleOutcomeStatus.NOT_APPLICABLE, o(r, "M02", "r2").status());
        assertEquals("no_comparison_entry", o(r, "M02", "g1d").reason());
    }

    @Test
    void everyFactGetsExactlyOneOutcomePerMedicationRule() {
        List<FactSnapshot> facts = concat(entry("g1", "Drug", "5 mg"), entry("g2", "Drug", "10 mg"),
                List.of(f("x", FactType.DIAGNOSIS, "g1", "text")));
        RuleSetResult r = run(facts);
        for (String rule : List.of("M01", "M02", "M03", "M04", "M05", "M06", "M07", "M09")) {
            for (FactSnapshot s : facts) {
                assertEquals(1, r.outcomes().stream().filter(x -> x.ruleId().equals(rule) && s.factId().equals(x.factId())).count(),
                        rule + "/" + s.factId());
            }
        }
        assertEquals("not_a_medication_fact", o(r, "M02", "x").reason());
    }

    @Test
    void invalidNamesBlockComparisonOfThatEntry() {
        RuleSetResult r = run(concat(entry("g1", "Drug", "5 mg"), List.of(f("n2", FactType.MEDICATION_NAME, "g2", "  "),
                f("d2", FactType.DOSE, "g2", "9 mg"))));
        assertTrue(m(r, "M02").isEmpty());
        assertEquals(RuleOutcomeStatus.NOT_ASSESSED, o(r, "M02", "d2").status());
    }

    @Test
    void differentMedicationsAreNeverCompared() {
        RuleSetResult r = run(concat(entry("g1", "Metformin", "500 mg"), entry("g2", "Aspirin", "75 mg")));
        assertTrue(r.findings().stream().noneMatch(x -> x.ruleId().equals("M02")));
        assertEquals("no_comparison_entry", o(r, "M02", "g1d").reason());
    }

    @Test
    void threeEntriesOfOneMedicationAreComparedPairwiseDeterministically() {
        RuleSetResult r = run(concat(entry("g1", "Drug", "5 mg"), entry("g2", "Drug", "10 mg"), entry("g3", "Drug", "5 mg")));
        Set<Set<String>> pairs = m(r, "M02").stream().map(MedicationRulesTest::pair).collect(Collectors.toSet());
        assertEquals(Set.of(Set.of("g1d", "g2d"), Set.of("g2d", "g3d")), pairs);
    }

    @Test
    void resultsDoNotDependOnFactOrderAndAreRepeatable() {
        List<FactSnapshot> facts = concat(entry("g1", "Drug", "5 mg"), entry("g2", "DRUG", "10 mg"), entry("g3", "Drug", "0.005 g"),
                List.of(f("g1r", FactType.ROUTE, "g1", "oral"), f("g2r", FactType.ROUTE, "g2", "IV")));
        RuleSetResult base = run(facts);
        for (int seed = 0; seed < 10; seed++) {
            List<FactSnapshot> shuffled = new ArrayList<>(facts);
            Collections.shuffle(shuffled, new Random(seed));
            RuleSetResult again = run(shuffled);
            assertEquals(fingerprints(base), fingerprints(again));
            assertEquals(outcomes(base), outcomes(again));
        }
    }

    @Test
    void findingsNeverClaimClinicalCorrectnessAndDetailsRecordBothOriginalValues() {
        RuleSetResult r = run(concat(entry("g1", "Drug", "5 mg"), entry("g2", "Drug", "10 mg")));
        RawFinding x = m(r, "M02").get(0);
        assertEquals("5 mg", x.details().get("primary.value"));
        assertEquals("10 mg", x.details().get("comparison.value"));
        assertEquals("5 mg", x.details().get("primary.extractedValue"));
        assertNotNull(x.comparisonEvidence());
        assertNotNull(x.primaryEvidence());
        assertTrue(x.severity().requiresReview() == x.reviewRequired());
    }

    @Test
    void correctedValuesAreComparedByTheirRecordedCurrentValue() {
        List<FactSnapshot> facts = concat(entry("g1", "Drug", "5 mg"),
                List.of(f("n2", FactType.MEDICATION_NAME, "g2", "Drug"),
                        f("d2", FactType.DOSE, "g2", "50 mg", "5 mg", FactStatus.UNVERIFIED)));
        RuleSetResult r = run(facts);
        assertTrue(m(r, "M02").isEmpty());
    }

    @Test
    void findingsDeclareEveryFactTheyDependOn() {
        List<FactSnapshot> g1 = List.of(f("n1", FactType.MEDICATION_NAME, "g1", "Drug"), f("d1", FactType.DOSE, "g1", "5 mg"),
                f("r1", FactType.ROUTE, "g1", "oral"));
        List<FactSnapshot> g2 = List.of(f("n2", FactType.MEDICATION_NAME, "g2", "Drug"), f("d2", FactType.DOSE, "g2", "9 mg"),
                f("r2", FactType.ROUTE, "g2", "oral"));
        RuleSetResult r = run(concat(g1, g2));
        // M02: both name facts (pairing) and both dose facts; the unrelated route facts are not dependencies
        assertEquals(Set.of("n1", "n2", "d1", "d2"), m(r, "M02").get(0).allDependencyFactIds());
        // M09 would depend on whole entries
        RuleSetResult dup = run(concat(g1, List.of(f("n2", FactType.MEDICATION_NAME, "g2", "Drug"),
                f("d2", FactType.DOSE, "g2", "5 mg"), f("r2", FactType.ROUTE, "g2", "oral"))));
        assertEquals(Set.of("n1", "d1", "r1", "n2", "d2", "r2"), m(dup, "M09").get(0).allDependencyFactIds());
        // M07: every fact of the entry
        RuleSetResult inc = run(List.of(f("a", FactType.MEDICATION_NAME, "g1", "Drug"), f("b", FactType.DOSE, "g1", "5 mg"),
                f("c", FactType.DOSE, "g1", "6 mg")));
        assertEquals(Set.of("a", "b", "c"), m(inc, "M07").get(0).allDependencyFactIds());
        // dependencies never change the fingerprint
        assertEquals(m(r, "M02").get(0).fingerprint(), m(run(concat(g1, g2)), "M02").get(0).fingerprint());
    }
    private static Set<String> fingerprints(RuleSetResult r) {
        return r.findings().stream().map(RawFinding::fingerprint).collect(Collectors.toCollection(java.util.TreeSet::new));
    }

    private static Set<String> outcomes(RuleSetResult r) {
        return r.outcomes().stream().map(x -> x.ruleId() + "|" + x.factId() + "|" + x.status() + "|" + x.reason())
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }
}
