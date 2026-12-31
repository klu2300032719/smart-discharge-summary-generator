package com.example.discharge.ledger.verification.evidence;

import static com.example.discharge.ledger.verification.rules.evidence.NegationScope.Status.MATCH;
import static com.example.discharge.ledger.verification.rules.evidence.NegationScope.Status.MISMATCH;
import static com.example.discharge.ledger.verification.rules.evidence.NegationScope.Status.NOT_ASSESSED;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.discharge.ledger.verification.rules.evidence.NegationScope;
import com.example.discharge.ledger.verification.rules.evidence.NegationScope.Status;
import org.junit.jupiter.api.Test;

class NegationScopeTest {

    private static NegationScope.Result assess(String value, String evidence) {
        return NegationScope.assess(value, evidence, 6);
    }

    private static void check(Status expected, String value, String evidence) {
        assertEquals(expected, assess(value, evidence).status(), "[" + value + "] vs [" + evidence + "] -> " + assess(value, evidence));
    }

    @Test
    void negatedEvidenceAffirmedFactIsAMismatch() {
        check(MISMATCH, "penicillin allergy", "No penicillin allergy");
        check(MISMATCH, "Patient has fever", "Patient denies fever");
        check(MISMATCH, "fever", "Patient denies fever");
        check(MISMATCH, "pneumonia", "Negative for pneumonia");
        check(MISMATCH, "fever", "Fever not present");
        check(MISMATCH, "chest pain", "Chest pain absent");
        check(MISMATCH, "pneumonia", "Pneumonia ruled out");
        check(MISMATCH, "fever", "fever negative");
        check(MISMATCH, "rash", "Free of rash");
        check(MISMATCH, "rash", "Absence of rash");
        check(MISMATCH, "vomiting", "Patient never had vomiting");
        check(MISMATCH, "headache", "without headache");
    }

    @Test
    void affirmedEvidenceNegatedFactIsAMismatchToo() {
        check(MISMATCH, "No penicillin allergy", "Allergies: penicillin allergy");
    }

    @Test
    void samePolarityMatches() {
        check(MATCH, "penicillin allergy", "Allergies: penicillin allergy");
        check(MATCH, "No penicillin allergy", "Allergies: No penicillin allergy");
        check(MATCH, "fever", "Patient reports fever");
        check(MATCH, "Patient denies fever", "Patient denies fever");
        check(MATCH, "No known drug allergies", "No known drug allergies");
    }

    @Test
    void hardBoundariesAndContrastWordsEndTheScope() {
        check(MATCH, "fever", "No. Fever");
        check(MATCH, "fever", "Denies cough but reports fever");
        check(MATCH, "fever", "Denies cough; fever present");
        check(MATCH, "fever", "Cough: none\nfever");
    }

    @Test
    void phrasesThatAreNotNegationsAreIgnored() {
        check(MATCH, "fever", "No change in fever");
        check(MATCH, "dose", "not only the dose");
    }

    @Test
    void listScopeIsAmbiguousAndNotGuessed() {
        assertEquals("ambiguous_negation_scope", assess("cough", "No fever, cough or rash").reason());
        assertEquals("ambiguous_negation_scope", assess("rash", "Denies fever and rash").reason());
    }

    @Test
    void windowIsConfigurable() {
        String evidence = "no history of recent mild fever";
        assertEquals(MISMATCH, NegationScope.assess("fever", evidence, 6).status());
        assertEquals(MATCH, NegationScope.assess("fever", evidence, 3).status());
    }

    @Test
    void notAssessedWhenTheTargetCannotBeLocated() {
        assertEquals("target_not_located", assess("headache", "Patient denies fever").reason());
        assertEquals("no_content_tokens", assess("the patient", "Patient denies fever").reason());
    }

    @Test
    void contradictingOccurrencesAreNotAssessed() {
        assertEquals("mixed_polarity_occurrences", assess("fever", "No fever. Fever").reason());
    }

    @Test
    void numbersAndUnitsAreLocatedToo() {
        check(MISMATCH, "500 mg", "Do not give 500 mg");
        check(MATCH, "500 mg", "Tab Paracetamol 500mg");
    }

    @Test
    void reportsBothPolarities() {
        NegationScope.Result r = assess("penicillin allergy", "No penicillin allergy");
        assertEquals(false, r.valueNegated());
        assertEquals(true, r.evidenceNegated());
    }
}
