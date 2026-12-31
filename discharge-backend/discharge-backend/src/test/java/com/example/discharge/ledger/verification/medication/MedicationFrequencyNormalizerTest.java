package com.example.discharge.ledger.verification.medication;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.verification.rules.medication.MedicationFrequencyNormalizer;
import com.example.discharge.ledger.verification.rules.medication.MedicationFrequencyNormalizer.Frequency;
import com.example.discharge.ledger.verification.rules.medication.MedicationFrequencyNormalizer.Relation;
import com.example.discharge.ledger.verification.rules.medication.Parsed;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class MedicationFrequencyNormalizerTest {

    private static Frequency f(String s) {
        Parsed<Frequency> p = MedicationFrequencyNormalizer.normalize(s);
        assertTrue(p.isOk(), s + " -> " + p.reason());
        return p.value();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "once daily|1/24h", "Once Daily|1/24h", "daily|1/24h", "once a day|1/24h", "once per day|1/24h",
            "1 time a day|1/24h", "every day|1/24h", "each day|1/24h",
            "twice daily|2/24h", "twice a day|2/24h", "2 times a day|2/24h", "2 times daily|2/24h", "two times a day|2/24h",
            "BID|2/24h", "b.i.d.|2/24h", "BD|2/24h",
            "three times daily|3/24h", "thrice daily|3/24h", "3 times per day|3/24h", "TID|3/24h", "TDS|3/24h",
            "four times daily|4/24h", "4 times a day|4/24h", "QID|4/24h", "q.i.d.|4/24h", "QDS|4/24h",
            "weekly|1/168h", "once weekly|1/168h", "once a week|1/168h", "twice weekly|2/168h", "3 times a week|3/168h",
            "every week|1/168h", "every other day|1/48h", "every other week|1/336h",
            "every 8 hours|1/8h", "every 8 hrs|1/8h", "every eight hours|1/8h", "every 12 h|1/12h", "every 2 days|1/48h",
            "every 2 weeks|1/336h", "every 6 hours|1/6h", "every 2.5 hours|1/2.5h",
            "q8h|1/8h", "q 8 h|1/8h", "Q6H|1/6h", "q12hrs|1/12h", "q4 hours|1/4h"})
    void supportedRates(String text, String canonical) {
        assertEquals(canonical, f(text).canonical(), text);
        assertFalse(f(text).asNeeded());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "PRN|prn", "as needed|prn", "as required|prn", "when needed|prn", "p.r.n.|prn", "if needed|prn",
            "twice daily PRN|2/24h prn", "every 6 hours as needed|1/6h prn", "q6h prn|1/6h prn",
            "once daily if required|1/24h prn", "as needed, three times daily|3/24h prn"})
    void asNeededQualifier(String text, String canonical) {
        assertEquals(canonical, f(text).canonical(), text);
        assertTrue(f(text).asNeeded());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "OD|ambiguous_abbreviation", "QD|ambiguous_abbreviation", "q.d.|ambiguous_abbreviation",
            "QOD|ambiguous_abbreviation", "HS|ambiguous_abbreviation", "qhs|ambiguous_abbreviation",
            "od at night|ambiguous_abbreviation", "bid qd|ambiguous_abbreviation",
            "1-2 times daily|range_not_supported", "q4-6h|range_not_supported", "every 4 to 6 hours|range_not_supported",
            "twice daily with food|timing_qualifier_unsupported", "at bedtime|timing_qualifier_unsupported",
            "every morning|timing_qualifier_unsupported", "once daily at night|timing_qualifier_unsupported",
            "monthly|ambiguous_period", "once a month|ambiguous_period", "yearly|ambiguous_period",
            "0 times a day|zero_frequency", "every 0 hours|zero_frequency", "q0h|zero_frequency",
            "every 1,5 hours|ambiguous_decimal_separator",
            "stat|unsupported_frequency", "once|unsupported_frequency", "regularly|unsupported_frequency",
            "5 times a fortnight|unsupported_frequency", "twice daily or so|unsupported_frequency",
            "\u0926\u093F\u0928 \u092E\u0947\u0902 \u0926\u094B \u092C\u093E\u0930|unsupported_language"})
    void unsupportedAndAmbiguousAreNotAssessed(String text, String reason) {
        Parsed<Frequency> p = MedicationFrequencyNormalizer.normalize(text);
        assertFalse(p.isOk(), text);
        assertEquals(reason, p.reason(), text);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", " . "})
    void emptyIsNotAssessed(String text) {
        assertEquals("value_empty", MedicationFrequencyNormalizer.normalize(text).reason());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "BID|twice daily|SAME_RATE", "BID|2 times a day|SAME_RATE", "once daily|every 24 hours|SAME_RATE",
            "q8h|every 8 hours|SAME_RATE", "q8h|TID|SAME_RATE", "q6h|QID|SAME_RATE", "weekly|every 7 days|SAME_RATE",
            "once weekly|q168h|SAME_RATE", "every other day|every 2 days|SAME_RATE", "PRN|as needed|SAME_RATE",
            "q6h prn|every 6 hours as needed|SAME_RATE"})
    void equivalentRates(String a, String b, Relation expected) {
        assertEquals(expected, MedicationFrequencyNormalizer.compare(f(a), f(b)).relation());
        assertEquals(expected, MedicationFrequencyNormalizer.compare(f(b), f(a)).relation());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "BID|TID", "BID|once daily", "q6h|q8h", "q8h|QID", "daily|weekly", "twice weekly|twice daily",
            "every 7 hours|every 8 hours", "q7h|q24h", "every other day|daily"})
    void differentRates(String a, String b) {
        assertEquals(Relation.DIFFERENT_RATE, MedicationFrequencyNormalizer.compare(f(a), f(b)).relation());
        assertEquals(Relation.DIFFERENT_RATE, MedicationFrequencyNormalizer.compare(f(b), f(a)).relation());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "BID|BID prn|prn_vs_scheduled", "as needed|daily|prn_vs_scheduled", "q6h prn|q8h|prn_vs_scheduled",
            "as needed|q6h prn|rate_unspecified"})
    void asNeededVersusScheduledIsNeverJudged(String a, String b, String reason) {
        MedicationFrequencyNormalizer.Comparison c = MedicationFrequencyNormalizer.compare(f(a), f(b));
        assertEquals(Relation.NOT_COMPARABLE, c.relation());
        assertEquals(reason, c.reason());
    }

    @org.junit.jupiter.api.Test
    void rateEqualityIsExactEvenWhenTheRateIsNotATerminatingDecimal() {
        // 1/7 per hour never rounds: q7h equals "every 7 hours" and differs from q7.0001h
        assertEquals(Relation.SAME_RATE, MedicationFrequencyNormalizer.compare(f("q7h"), f("every 7 hours")).relation());
        assertEquals(Relation.DIFFERENT_RATE, MedicationFrequencyNormalizer.compare(f("q7h"), f("q7.0001h")).relation());
    }

    @org.junit.jupiter.api.Test
    void sameRateDoesNotClaimIdenticalDosingTimes() {
        // documented: q8h and TID have the same administrations per day, nothing more is asserted
        assertEquals(Relation.SAME_RATE, MedicationFrequencyNormalizer.compare(f("q8h"), f("TID")).relation());
    }
}
