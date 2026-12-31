package com.example.discharge.ledger.verification.evidence;

import static com.example.discharge.ledger.verification.evidence.EvidenceTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.service.GroundingVerifier;
import com.example.discharge.ledger.verification.domain.EvidenceState;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.domain.SupportState;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleSetResult;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EvidenceRulesTest {

    static final String RX = "Tab Paracetamol 500 mg twice daily\nTab Aspirin 75 mg once daily\n";

    private static void assertOutcome(RuleSetResult r, String rule, String fact, RuleOutcomeStatus status, String reason) {
        RuleOutcome o = outcome(r, rule, fact);
        assertEquals(status, o.status(), rule + " status for " + fact + " (reason " + o.reason() + ")");
        if (reason != null) assertEquals(reason, o.reason(), rule + " reason for " + fact);
    }

    // ================================================================== structure

    @Test
    void everyRuleReportsExactlyOneOutcomePerFact() {
        SourcePageSnapshot p = page(RX);
        List<FactSnapshot> facts = List.of(fact("f1", FactType.MEDICATION_NAME, "Paracetamol", p, "Tab Paracetamol"),
                fact("f2", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg"));
        RuleSetResult r = run(facts, List.of(p));
        assertEquals(7 * 2, r.outcomes().size());
        for (String rule : List.of("E01", "E02", "E03", "E04", "E05", "E06", "E07")) {
            for (String f : List.of("f1", "f2")) outcome(r, rule, f);
        }
    }

    @Test
    void aCleanFactPassesWithoutBeingCalledClinicallyCorrect() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg"), 93.0);
        RuleSetResult r = run(f, p);
        assertTrue(r.findings().isEmpty());
        for (String rule : List.of("E01", "E02", "E03", "E04", "E06", "E07")) {
            assertOutcome(r, rule, "f1", RuleOutcomeStatus.PASS, null);
        }
        assertOutcome(r, "E05", "f1", RuleOutcomeStatus.NOT_APPLICABLE, "not_corrected");
        var s = states(r, f, p);
        assertEquals(EvidenceState.EXISTS, s.evidenceState());
        assertEquals(SupportState.TEXTUALLY_SUPPORTED, s.supportState());
    }

    @Test
    void evaluationIsDeterministicAndIndependentOfInputOrder() {
        SourcePageSnapshot p = page(RX);
        List<FactSnapshot> facts = new ArrayList<>(List.of(
                fact("f1", FactType.DOSE, "50 mg", p, "Tab Paracetamol 500 mg"),
                fact("f2", FactType.DOSE, "75 mg", p, "Tab Aspirin 75 mg"),
                fact("f3", FactType.MEDICATION_NAME, "Warfarin", p, "Tab Aspirin")));
        RuleSetResult a = run(facts, List.of(p));
        Collections.reverse(facts);
        RuleSetResult b = run(facts, List.of(p));
        assertEquals(a, b);
        assertEquals(a.inputHash(), b.inputHash());
        assertEquals(a.configHash(), b.configHash());
    }

    // ================================================================== E01

    @Test
    void e01_emptyEvidence() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "", null, null, 1, p.contentHash(), null, 1);
        RuleSetResult r = run(f, p);
        assertEquals(FindingType.EVIDENCE_MISSING, findings(r, "E01").get(0).type());
        assertEquals(FindingSeverity.HIGH, findings(r, "E01").get(0).severity());
        assertOutcome(r, "E01", "f1", RuleOutcomeStatus.FINDING, "evidence_text_missing");
        for (String rule : List.of("E02", "E03", "E04", "E06", "E07")) {
            assertOutcome(r, rule, "f1", RuleOutcomeStatus.NOT_ASSESSED, "evidence_missing");
        }
        var s = states(r, f, p);
        assertEquals(EvidenceState.NONE, s.evidenceState());
        assertEquals(SupportState.UNSUPPORTED, s.supportState());
    }

    @Test
    void e01_sentinelValues() {
        SourcePageSnapshot p = page(RX);
        for (String sentinel : List.of("(none)", "  (NONE) ", "N/A", "null", "-")) {
            FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", sentinel, null, null, 1, p.contentHash(), null, 1);
            assertOutcome(run(f, p), "E01", "f1", RuleOutcomeStatus.FINDING, "evidence_text_missing");
        }
    }

    @Test
    void e01_missingOffsetsButEvidencePresentOnPage() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Paracetamol 500 mg", null, null, 1, p.contentHash(), null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E01", "f1", RuleOutcomeStatus.FINDING, "offsets_missing");
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.PASS, null); // the text IS on the page: E01 owns the offset problem
        assertEquals(EvidenceState.EXISTS, states(r, f, p).evidenceState());
    }

    @Test
    void e01_emptyOffsetRangeIsInvalid() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Paracetamol 500 mg", 4, 4, 1, p.contentHash(), null, 1);
        assertOutcome(run(f, p), "E01", "f1", RuleOutcomeStatus.FINDING, "offsets_invalid");
    }

    @Test
    void e01_blankDocumentReference() {
        SourcePageSnapshot p = page(RX);
        var ev = new com.example.discharge.ledger.api.EvidenceSnapshot(" ", 1, "Tab Paracetamol", 0, 15, p.contentHash());
        FactSnapshot f = new FactSnapshot("f1", CASE, FactType.MEDICATION_NAME, null,
                com.example.discharge.ledger.domain.FactOrigin.EXTRACTED, "Paracetamol", "Paracetamol",
                com.example.discharge.ledger.domain.FactStatus.UNVERIFIED, ev, GroundingStatus.GROUNDED, null, null, null, 1);
        RuleSetResult r = run(List.of(f), List.of(p));
        assertOutcome(r, "E01", "f1", RuleOutcomeStatus.FINDING, "page_reference_missing");
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.FINDING, "page_not_found");
    }

    // ================================================================== E02

    @Test
    void e02_pageThatDoesNotExist() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Paracetamol 500 mg", 0, 22, 9, "x", null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.FINDING, "page_not_found");
        assertEquals(FindingType.EVIDENCE_NOT_IN_SOURCE, findings(r, "E02").get(0).type());
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.NOT_ASSESSED, "source_page_missing");
        assertEquals(EvidenceState.NONE, states(r, f, null).evidenceState()); // page 9 does not exist
    }

    @Test
    void e02_textNotOnPage() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Ibuprofen 400 mg", 0, 20, 1, p.contentHash(), null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.FINDING, "text_not_on_page");
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.NOT_ASSESSED, "evidence_not_in_source");
        var s = states(r, f, p);
        assertEquals(EvidenceState.NONE, s.evidenceState());
        assertEquals(SupportState.UNSUPPORTED, s.supportState());
    }

    @Test
    void e02_offsetsDoNotPointAtTheText() {
        SourcePageSnapshot p = page(RX);
        // the text exists, but at 35.., not at 0..22
        FactSnapshot f = raw("f1", FactType.DOSE, "75 mg", "75 mg", "Tab Aspirin 75 mg", 0, 17, 1, p.contentHash(), null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.FINDING, "offsets_do_not_match_text");
        assertEquals(EvidenceState.EXISTS, states(r, f, p).evidenceState());
    }

    @Test
    void e02_offsetsBeyondThePage() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "75 mg", "75 mg", "Tab Aspirin 75 mg", 500, 517, 1, p.contentHash(), null, 1);
        assertOutcome(run(f, p), "E02", "f1", RuleOutcomeStatus.FINDING, "offsets_out_of_range");
    }

    @Test
    void e02_sourcePageHashMismatch() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Paracetamol 500 mg", 0, 22, 1,
                "0".repeat(64), null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.FINDING, "page_hash_mismatch");
        assertEquals("0".repeat(64), findings(r, "E02").get(0).details().get("recordedPageHash"));
    }

    @Test
    void e02_doesNotTrustTheStoredGroundingStatus() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Ibuprofen 400 mg", 0, 20, 1, p.contentHash(), null, 1);
        assertEquals(GroundingStatus.GROUNDED, f.storedGroundingStatus()); // Module 1 label says GROUNDED
        assertOutcome(run(f, p), "E02", "f1", RuleOutcomeStatus.FINDING, "text_not_on_page");
    }

    @Test
    void e02_whitespaceOnlyDifferenceIsAcceptedButWeak() {
        SourcePageSnapshot p = page("Tab  Paracetamol   500 mg twice daily\n");
        FactSnapshot f = raw("f1", FactType.DOSE, "500 mg", "500 mg", "Tab Paracetamol 500 mg", 0, 25, 1, p.contentHash(), null, 1);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.PASS, "NORMALIZED_AT_OFFSETS");
        assertOutcome(r, "E07", "f1", RuleOutcomeStatus.FINDING, "normalized_grounding");
    }

    // ================================================================== E03 (with the Module 1 comparison)

    /** value, evidence quote, page text: cases where Module 1's substring logic reports GROUNDED. */
    private record Trap(String value, String quote, String page) {}

    private static final List<Trap> MODULE1_PASSES_BUT_VALUE_IS_WRONG = List.of(
            new Trap("500 mg", "Tab Paracetamol 1500 mg", "Tab Paracetamol 1500 mg twice daily\n"),
            new Trap("250 mg", "Tab Ibuprofen 1250 mg", "Tab Ibuprofen 1250 mg\n"),
            new Trap("5 mg", "Tab Enalapril 25 mg", "Tab Enalapril 25 mg\n"),
            new Trap("5 mg", "Tab Enalapril 0.5 mg", "Tab Enalapril 0.5 mg\n"),
            new Trap("0.5 mg", "Tab Clonazepam 10.5 mg", "Tab Clonazepam 10.5 mg\n"));

    @Test
    void e03_regression_module1PassesWhatModule2bRejects() {
        GroundingVerifier module1 = new GroundingVerifier();
        for (Trap t : MODULE1_PASSES_BUT_VALUE_IS_WRONG) {
            // baseline B0: unchanged Module 1 says the value is grounded (weakness F1)
            assertTrue(module1.verify(t.page(), t.value(), t.quote()).status().isGrounded(),
                    "Module 1 is expected to accept " + t);
            // B2: Module 2B reports the unsupported value
            SourcePageSnapshot p = page(t.page());
            FactSnapshot f = fact("f1", FactType.DOSE, t.value(), p, t.quote());
            RuleSetResult r = run(f, p);
            assertEquals(1, findings(r, "E03").size(), "E03 must flag " + t);
            assertEquals(FindingType.VALUE_NOT_SUPPORTED, findings(r, "E03").get(0).type());
            assertEquals(SupportState.UNSUPPORTED, states(r, f, p).supportState());
        }
    }

    @Test
    void e03_regression_paracetamol500Versus1500() {
        SourcePageSnapshot p = page("Tab Paracetamol 1500 mg\n");
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 1500 mg");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.FINDING, "quantity_not_found");
        RawFinding finding = findings(r, "E03").get(0);
        assertEquals(FindingSeverity.HIGH, finding.severity());
        assertTrue(finding.reviewRequired());
        assertEquals("500 mg", finding.details().get("value"));
    }

    @Test
    void e03_otherValuesThatAreReallyStated() {
        SourcePageSnapshot p = page("Tab Paracetamol 500mg  BD for 5 days\n");
        for (String[] c : new String[][] {{"500 mg", "Tab Paracetamol 500mg"}, {"BD", "BD for 5 days"},
                {"5 days", "for 5 days"}, {"Paracetamol", "Tab Paracetamol"}}) {
            FactSnapshot f = fact("f1", FactType.DOSE, c[0], p, c[1]);
            assertOutcome(run(f, p), "E03", "f1", RuleOutcomeStatus.PASS, null);
        }
    }

    @Test
    void e03_unparseableValueIsNotAssessed() {
        SourcePageSnapshot p = page("Tab ??? twice daily\n");
        FactSnapshot f = fact("f1", FactType.DOSE, "???", p, "Tab ???");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.NOT_ASSESSED, "value_not_parseable");
        assertEquals(SupportState.NOT_ASSESSED, states(r, f, p).supportState());
    }

    // ================================================================== E04

    @Test
    void e04_negationDroppedFromAllergy_isCriticalAndRegressionAgainstModule1() {
        String text = "Allergies: No penicillin allergy\n";
        SourcePageSnapshot p = page(text);
        FactSnapshot f = fact("f1", FactType.ALLERGY, "penicillin allergy", p, "No penicillin allergy");
        assertTrue(new GroundingVerifier().verify(text, "penicillin allergy", "No penicillin allergy").status().isGrounded(),
                "Module 1 accepts it (weakness F2)");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.PASS, null); // the words ARE in the evidence
        assertOutcome(r, "E04", "f1", RuleOutcomeStatus.FINDING, "polarity_mismatch");
        RawFinding finding = findings(r, "E04").get(0);
        assertEquals(FindingType.ASSERTION_MISMATCH, finding.type());
        assertEquals(FindingSeverity.CRITICAL, finding.severity());
        assertEquals("true", finding.details().get("evidenceNegated"));
        assertEquals("false", finding.details().get("valueNegated"));
        assertEquals(SupportState.UNSUPPORTED, states(r, f, p).supportState());
    }

    @Test
    void e04_deniesFever() {
        SourcePageSnapshot p = page("Patient denies fever\n");
        FactSnapshot f = fact("f1", FactType.DIAGNOSIS, "Patient has fever", p, "Patient denies fever");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E04", "f1", RuleOutcomeStatus.FINDING, "polarity_mismatch");
        assertEquals(FindingSeverity.HIGH, findings(r, "E04").get(0).severity());
    }

    @Test
    void e04_faithfulNegationIsNotAFinding() {
        SourcePageSnapshot p = page("Allergies: No penicillin allergy\n");
        FactSnapshot f = fact("f1", FactType.ALLERGY, "No penicillin allergy", p, "No penicillin allergy");
        RuleSetResult r = run(f, p);
        assertTrue(r.findings().stream().noneMatch(x -> x.ruleId().equals("E04")));
        assertOutcome(r, "E04", "f1", RuleOutcomeStatus.PASS, "both_negated");
        assertEquals(SupportState.TEXTUALLY_SUPPORTED, states(r, f, p).supportState());
    }

    @Test
    void e04_ambiguousScopeIsNotAssessed() {
        SourcePageSnapshot p = page("Denies fever, cough and rash\n");
        FactSnapshot f = fact("f1", FactType.DIAGNOSIS, "cough", p, "Denies fever, cough and rash");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E04", "f1", RuleOutcomeStatus.NOT_ASSESSED, "ambiguous_negation_scope");
        assertEquals(SupportState.NOT_ASSESSED, states(r, f, p).supportState());
    }

    // ================================================================== E05

    @Test
    void e05_supportedCorrectionPasses() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = corrected("f1", FactType.DOSE, "50 mg", "500 mg", p, "Tab Paracetamol 500 mg");
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E03", "f1", RuleOutcomeStatus.NOT_APPLICABLE, "value_corrected_see_E05");
        assertOutcome(r, "E05", "f1", RuleOutcomeStatus.PASS, null);
        assertTrue(findings(r, "E03").isEmpty());
        assertEquals(SupportState.TEXTUALLY_SUPPORTED, states(r, f, p).supportState());
    }

    @Test
    void e05_unsupportedCorrectionIsReportedForReviewNotRejected() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = corrected("f1", FactType.DOSE, "500 mg", "650 mg", p, "Tab Paracetamol 500 mg");
        RuleSetResult r = run(f, p);
        RawFinding finding = findings(r, "E05").get(0);
        assertEquals(FindingType.CORRECTION_UNSUPPORTED, finding.type());
        assertEquals(FindingSeverity.MEDIUM, finding.severity());
        assertTrue(finding.reviewRequired());
        assertEquals("500 mg", finding.details().get("extractedValue"));
        assertEquals("650 mg", finding.details().get("correctedValue"));
        assertTrue(finding.details().get("note").contains("does not reject"));
        assertEquals(SupportState.UNSUPPORTED, states(r, f, p).supportState());
    }

    // ================================================================== E06

    @Test
    void e06_repeatedEvidenceKeepsEveryLocation() {
        SourcePageSnapshot p = page("Tab Aspirin 75 mg\nsome text\nTab Aspirin 75 mg\n");
        FactSnapshot f = fact("f1", FactType.DOSE, "75 mg", p, "Tab Aspirin 75 mg");
        RuleSetResult r = run(f, p);
        RawFinding finding = findings(r, "E06").get(0);
        assertEquals(FindingType.EVIDENCE_AMBIGUOUS, finding.type());
        assertEquals("2", finding.details().get("occurrenceCount"));
        assertEquals("0-17;28-45", finding.details().get("occurrences"));
        assertEquals("0", finding.details().get("storedStart"));
        assertEquals(SupportState.AMBIGUOUS, states(r, f, p).supportState());
    }

    @Test
    void e06_uniqueEvidencePasses() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg");
        assertOutcome(run(f, p), "E06", "f1", RuleOutcomeStatus.PASS, "single_occurrence");
    }

    @Test
    void e06_occurrencesAreCappedButCounted() {
        String line = "Tab Aspirin 75 mg\n";
        SourcePageSnapshot p = page(line.repeat(30));
        FactSnapshot f = fact("f1", FactType.DOSE, "75 mg", p, "Tab Aspirin 75 mg");
        RawFinding finding = findings(run(f, p), "E06").get(0);
        assertEquals("30", finding.details().get("occurrenceCount"));
        assertEquals("true", finding.details().get("occurrencesTruncated"));
        assertEquals(20, finding.details().get("occurrences").split(";").length);
    }

    // ================================================================== E07

    @Test
    void e07_nullOcrConfidenceIsNotAssessedNeverPass() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg");
        assertNull(f.ocrConfidence());
        assertOutcome(run(f, p), "E07", "f1", RuleOutcomeStatus.NOT_ASSESSED, "ocr_confidence_unknown");
    }

    @Test
    void e07_lowOcrConfidenceIsWeakGrounding() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg"), 41.5);
        RuleSetResult r = run(f, p);
        assertOutcome(r, "E07", "f1", RuleOutcomeStatus.FINDING, "low_ocr_confidence");
        RawFinding finding = findings(r, "E07").get(0);
        assertEquals(FindingType.WEAK_GROUNDING, finding.type());
        assertEquals(FindingSeverity.LOW, finding.severity());
        assertFalse(finding.reviewRequired());
        assertEquals(SupportState.TEXTUALLY_SUPPORTED, states(r, f, p).supportState()); // quality, not support
    }

    @Test
    void e07_thresholdsAreConfigurationDriven() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg"), 41.5);
        EvidenceRuleConfig lenient = EvidenceRuleConfig.from(Map.of(EvidenceRuleConfig.MIN_OCR_CONFIDENCE, "30"));
        RuleSetResult r = EvidenceRules.ruleSet(lenient).evaluate(CASE, List.of(f), List.of(p));
        assertOutcome(r, "E07", "f1", RuleOutcomeStatus.PASS, null);
        assertNotEquals(run(f, p).configHash(), r.configHash());
    }

    @Test
    void e07_evidenceNearTheLengthLimit() {
        String quote = "Tab Paracetamol 500 mg " + "x".repeat(230);
        SourcePageSnapshot p = page(quote + "\n");
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "500 mg", p, quote), 99.0);
        assertOutcome(run(f, p), "E07", "f1", RuleOutcomeStatus.FINDING, "near_length_limit");
    }

    @Test
    void e07_veryShortEvidence() {
        SourcePageSnapshot p = page("500\n");
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "5", p, "50"), 99.0);
        assertOutcome(run(f, p), "E07", "f1", RuleOutcomeStatus.FINDING, "very_short_evidence");
    }

    @Test
    void e07_highConfidenceExactEvidencePasses() {
        SourcePageSnapshot p = page(RX);
        FactSnapshot f = withOcr(fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg"), 88.0);
        assertOutcome(run(f, p), "E07", "f1", RuleOutcomeStatus.PASS, null);
    }

    // ================================================================== language

    @Test
    void nonEnglishPagesAreNotAssessedForValueRulesButEvidenceExistenceIsChecked() {
        String hindi = "\u091f\u0948\u092c \u092a\u0948\u0930\u093e\u0938\u093f\u091f\u093e\u092e\u094b\u0932 500 mg\n";
        SourcePageSnapshot p = page(1, hindi, "hin");
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", p, "\u092a\u0948\u0930\u093e\u0938\u093f\u091f\u093e\u092e\u094b\u0932 500 mg");
        RuleSetResult r = run(f, p);
        for (String rule : List.of("E03", "E04")) {
            assertOutcome(r, rule, "f1", RuleOutcomeStatus.NOT_ASSESSED, "unsupported_language");
        }
        assertOutcome(r, "E05", "f1", RuleOutcomeStatus.NOT_APPLICABLE, "not_corrected");
        assertOutcome(r, "E01", "f1", RuleOutcomeStatus.PASS, null);
        assertOutcome(r, "E02", "f1", RuleOutcomeStatus.PASS, null);
        assertTrue(r.findings().isEmpty());
        var s = states(r, f, p);
        assertEquals(EvidenceState.EXISTS, s.evidenceState());
        assertEquals(SupportState.NOT_ASSESSED, s.supportState());
    }

    @Test
    void unknownOrMixedLanguagePagesAreNotAssessedEither() {
        for (String lang : new String[] {null, "eng+tel", "ENG"}) {
            SourcePageSnapshot p = page(1, RX, lang);
            FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 500 mg");
            assertOutcome(run(f, p), "E03", "f1", RuleOutcomeStatus.NOT_ASSESSED, "unsupported_language");
        }
    }

    @Test
    void aNonLatinValueOnAnEnglishPageIsNotAssessed() {
        SourcePageSnapshot p = page("Tab \u092a\u0948\u0930\u093e 500 mg\n");
        FactSnapshot f = fact("f1", FactType.MEDICATION_NAME, "\u092a\u0948\u0930\u093e", p, "Tab \u092a\u0948\u0930\u093e");
        assertOutcome(run(f, p), "E03", "f1", RuleOutcomeStatus.NOT_ASSESSED, "unsupported_language");
    }

    // ================================================================== identity

    @Test
    void findingFingerprintIgnoresStatusAndVersionButNotTheValue() {
        SourcePageSnapshot p = page("Tab Paracetamol 1500 mg\n");
        FactSnapshot f1 = fact("f1", FactType.DOSE, "500 mg", p, "Tab Paracetamol 1500 mg");
        FactSnapshot approved = new FactSnapshot(f1.factId(), f1.caseId(), f1.factType(), f1.groupId(), f1.origin(),
                f1.extractedValue(), f1.currentValue(), com.example.discharge.ledger.domain.FactStatus.APPROVED,
                f1.evidence(), f1.storedGroundingStatus(), null, null, null, 7);
        String before = findings(run(f1, p), "E03").get(0).fingerprint();
        String afterApproval = findings(run(approved, p), "E03").get(0).fingerprint();
        assertEquals(before, afterApproval);
        FactSnapshot other = fact("f1", FactType.DOSE, "150 mg", p, "Tab Paracetamol 1500 mg");
        assertEquals(1, findings(run(other, p), "E03").size());
        assertNotEquals(before, findings(run(other, p), "E03").get(0).fingerprint());
    }

    // ================================================================== config

    @Test
    void configurationRoundTripsAndRejectsNonsense() {
        EvidenceRuleConfig d = EvidenceRuleConfig.defaults();
        assertEquals(d, EvidenceRuleConfig.from(d.toMap()));
        assertEquals(60.0, d.minOcrConfidence());
        assertEquals(300, d.evidenceMaxLength());
        assertThrows(IllegalArgumentException.class, () -> EvidenceRuleConfig.from(Map.of(EvidenceRuleConfig.NEAR_LENGTH_RATIO, "2")));
        assertThrows(IllegalArgumentException.class, () -> EvidenceRuleConfig.from(Map.of(EvidenceRuleConfig.MIN_OCR_CONFIDENCE, "abc")));
        assertThrows(IllegalArgumentException.class, () -> EvidenceRuleConfig.from(Map.of(EvidenceRuleConfig.NEGATION_WINDOW, "0")));
    }
}
