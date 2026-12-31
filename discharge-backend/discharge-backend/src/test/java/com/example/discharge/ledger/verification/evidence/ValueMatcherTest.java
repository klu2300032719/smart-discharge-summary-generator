package com.example.discharge.ledger.verification.evidence;

import static com.example.discharge.ledger.verification.rules.evidence.ValueMatcher.Status.NOT_ASSESSED;
import static com.example.discharge.ledger.verification.rules.evidence.ValueMatcher.Status.NOT_SUPPORTED;
import static com.example.discharge.ledger.verification.rules.evidence.ValueMatcher.Status.SUPPORTED;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.discharge.ledger.verification.rules.evidence.ValueMatcher;
import com.example.discharge.ledger.verification.rules.evidence.ValueMatcher.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ValueMatcherTest {

    private static void check(Status expected, String value, String evidence) {
        assertEquals(expected, ValueMatcher.supports(value, evidence).status(),
                "value [" + value + "] against evidence [" + evidence + "]");
    }

    // ---- substring traps: the numbers inside a bigger number are NOT the value

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "500 mg | Tab Paracetamol 1500 mg",
            "250 mg | Tab Ibuprofen 1250 mg",
            "5 mg | Tab Enalapril 25 mg",
            "5 mg | Tab Enalapril 0.5 mg",
            "125 mg | Tab Cefuroxime 1250 mg",
            "0.5 mg | Tab Clonazepam 10.5 mg",
            "1 | Take 1.5 tablets",
            "1 | Take 1,500 tablets",
            "500 | 1500",
            "20 mg | Take 10-20 mg",
            "tablet | Take two tablets",
            "mg | Tab 5 mg/ml",
            "500 mg | Tab Paracetamol 500 mg/day"})
    void substringTrapsAreNotSupported(String value, String evidence) {
        check(NOT_SUPPORTED, value.strip(), evidence.strip());
    }

    // ---- genuine support, despite differences in whitespace, case, punctuation and number format

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "500 mg | Tab Paracetamol 500 mg",
            "500 mg | Tab Paracetamol 500mg",
            "500mg | Tab Paracetamol 500 mg",
            "500 MG | Tab Paracetamol 500  mg twice daily",
            "500 mg | (500 mg).",
            "0.5 g | Inj X 0.5 g IV",
            "0.50 g | Inj X 0.5 g IV",
            "0.5 g | Inj X 0.50 g IV",
            "500 mg | Tab 500.0 mg",
            "Paracetamol | Tab. Paracetamol, 500 mg",
            "twice daily | Twice-daily after food",
            "BD | tab x bd",
            "5 % | Dextrose 5% infusion",
            "mg/ml | 5 mg/ml",
            "2 | take 2 tablets",
            "120/80 | BP 120/80 mmHg"})
    void genuinelySupportedValuesAreRecognised(String value, String evidence) {
        check(SUPPORTED, value.strip(), evidence.strip());
    }

    @Test
    void lineBreaksInEvidenceAreWhitespace() {
        check(SUPPORTED, "three times daily", "Three  times\ndaily");
        check(SUPPORTED, "500 mg", "Tab 500\r\nmg");
    }

    @Test
    void unitsAreNeverConvertedHere() {
        // unit equivalence is the job of the medication rules (Module 2C); the text does not say "0.5 g"
        check(NOT_SUPPORTED, "0.5 g", "Tab X 500 mg");
        check(NOT_SUPPORTED, "1 g", "Tab X 1000 mg");
        check(NOT_SUPPORTED, "50 mcg", "Tab X 50 \u00b5g");
    }

    @Test
    void valuesThatCannotBeHandledSafelyAreNotAssessedNeverGuessed() {
        assertEquals("value_empty", ValueMatcher.supports("  ", "Tab X").reason());
        assertEquals(NOT_ASSESSED, ValueMatcher.supports("???", "Tab ???").status());
        assertEquals("value_not_parseable", ValueMatcher.supports("???", "Tab ???").reason());
        assertEquals("ambiguous_decimal_separator", ValueMatcher.supports("1,5 mg", "Tab 1,5 mg").reason());
        assertEquals("unsupported_language",
                ValueMatcher.supports("\u092a\u0948\u0930\u093e\u0938\u093f\u091f\u093e\u092e\u094b\u0932", "Tab X").reason());
    }

    @Test
    void theMicroSignIsTolerated() {
        check(SUPPORTED, "50 \u00b5g", "Tab X 50 \u00b5g daily");
        check(SUPPORTED, "50 \u03bcg", "Tab X 50 \u00b5g daily");
    }
}
