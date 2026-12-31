package com.example.discharge.ledger.verification.medication;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.verification.rules.medication.MedicationDurationNormalizer;
import com.example.discharge.ledger.verification.rules.medication.MedicationDurationNormalizer.Duration;
import com.example.discharge.ledger.verification.rules.medication.MedicationRouteNormalizer;
import com.example.discharge.ledger.verification.rules.medication.MedicationRouteNormalizer.Route;
import com.example.discharge.ledger.verification.rules.medication.Parsed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class MedicationDurationAndRouteNormalizerTest {

    // ------------------------------------------------------------------ duration

    private static Duration d(String s) {
        Parsed<Duration> p = MedicationDurationNormalizer.normalize(s);
        assertTrue(p.isOk(), s + " -> " + p.reason());
        return p.value();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "7 days|7 day", "7 DAYS|7 day", "7d|7 day", "for 7 days|7 day", "1 day|1 day", "seven days|7 day",
            "1 week|1 week", "2 weeks|2 week", "2wks|2 week", "for two weeks|2 week", "1.5 weeks|1.5 week",
            "48 hours|48 hour", "12 hrs|12 hour", "6h|6 hour",
            "1 month|1 month", "3 months|3 month", "2 mos|2 month", "1 year|1 year"})
    void supportedDurations(String text, String canonical) {
        assertEquals(canonical, d(text).canonical(), text);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ongoing|open_ended_duration", "until review|open_ended_duration", "long-term|open_ended_duration",
            "lifelong|open_ended_duration", "continuous|open_ended_duration",
            "5-7 days|range_not_supported", "1 to 2 weeks|range_not_supported",
            "7 m|ambiguous_unit_abbreviation", "x7|ambiguous_unit_abbreviation", "x 7 days|ambiguous_unit_abbreviation",
            "1 y|ambiguous_unit_abbreviation", "0 days|zero_duration", "1,5 weeks|ambiguous_decimal_separator",
            "a few days|unsupported_duration", "7|unsupported_duration", "days|unsupported_duration",
            "7 fortnights|unsupported_duration", "7 days or until better|unsupported_duration",
            "\u0969 \u0926\u093F\u0928|unsupported_language"})
    void unsupportedAndAmbiguousAreNotAssessed(String text, String reason) {
        Parsed<Duration> p = MedicationDurationNormalizer.normalize(text);
        assertFalse(p.isOk(), text);
        assertEquals(reason, p.reason(), text);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void emptyDurationIsNotAssessed(String text) {
        assertEquals("value_empty", MedicationDurationNormalizer.normalize(text).reason());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"7 days|1 week|SAME", "14 days|2 weeks|SAME", "48 hours|2 days|SAME",
            "1.5 weeks|252 hours|SAME", "1 month|1 month|SAME", "3 months|3 months|SAME", "1 year|1 year|SAME",
            "7 days|2 weeks|DIFFERENT", "1 week|8 days|DIFFERENT", "1 week|2 weeks|DIFFERENT", "1 month|2 months|DIFFERENT",
            "1 month|30 days|NOT_COMPARABLE", "1 month|4 weeks|NOT_COMPARABLE", "1 year|365 days|NOT_COMPARABLE",
            "1 month|1 year|NOT_COMPARABLE"})
    void durationComparisonIsExactAndNeverConvertsCalendarUnits(String a, String b,
                                                                MedicationDurationNormalizer.Relation expected) {
        assertEquals(expected, MedicationDurationNormalizer.compare(d(a), d(b)).relation());
        assertEquals(expected, MedicationDurationNormalizer.compare(d(b), d(a)).relation());
    }

    @Test
    void calendarMismatchCarriesAReason() {
        assertEquals("calendar_unit_ambiguous",
                MedicationDurationNormalizer.compare(d("1 month"), d("30 days")).reason());
    }

    // ------------------------------------------------------------------ route

    @ParameterizedTest
    @CsvSource({"PO,ORAL", "p.o.,ORAL", "oral,ORAL", "Orally,ORAL", "by mouth,ORAL", "per os,ORAL",
            "IV,INTRAVENOUS", "i.v.,INTRAVENOUS", "intravenous,INTRAVENOUS", "IM,INTRAMUSCULAR", "intramuscular,INTRAMUSCULAR",
            "SC,SUBCUTANEOUS", "s.c.,SUBCUTANEOUS", "subcutaneous,SUBCUTANEOUS", "subcut,SUBCUTANEOUS",
            "topical,TOPICAL", "SL,SUBLINGUAL", "sublingual,SUBLINGUAL", "PR,RECTAL", "rectal,RECTAL",
            "inhaled,INHALED", "inhalation,INHALED", "ophthalmic,OPHTHALMIC", "otic,OTIC", "intranasal,NASAL",
            "transdermal,TRANSDERMAL"})
    void supportedRoutes(String text, Route expected) {
        assertEquals(expected, MedicationRouteNormalizer.normalize(text).value(), text);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "SQ|ambiguous_abbreviation", "subQ|ambiguous_abbreviation", "sub q|ambiguous_abbreviation",
            "OD|ambiguous_abbreviation", "OS|ambiguous_abbreviation", "OU|ambiguous_abbreviation",
            "AD|ambiguous_abbreviation", "AS|ambiguous_abbreviation", "AU|ambiguous_abbreviation",
            "IV/IM|multiple_routes", "IV or PO|multiple_routes", "oral, rectal|multiple_routes",
            "IM and IV|multiple_routes", "PO/NG|multiple_routes",
            "gargle|unsupported_route", "oral route|unsupported_route", "via PEG tube|unsupported_route",
            "\u092E\u0941\u0902\u0939 \u0938\u0947|unsupported_language"})
    void unsupportedAndAmbiguousRoutesAreNotAssessed(String text, String reason) {
        Parsed<Route> p = MedicationRouteNormalizer.normalize(text);
        assertFalse(p.isOk(), text);
        assertEquals(reason, p.reason(), text);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void emptyRouteIsNotAssessed(String text) {
        assertEquals("value_empty", MedicationRouteNormalizer.normalize(text).reason());
    }

    @Test
    void synonymsOfOneRouteCompareSameAndDifferentRoutesDiffer() {
        Route po = MedicationRouteNormalizer.normalize("by mouth").value();
        assertTrue(MedicationRouteNormalizer.compare(po, MedicationRouteNormalizer.normalize("PO").value()).same());
        assertFalse(MedicationRouteNormalizer.compare(po, MedicationRouteNormalizer.normalize("IV").value()).same());
    }
}
