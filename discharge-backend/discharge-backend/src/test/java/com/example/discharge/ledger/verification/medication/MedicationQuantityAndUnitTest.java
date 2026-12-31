package com.example.discharge.ledger.verification.medication;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.verification.rules.medication.MedicationQuantityParser;
import com.example.discharge.ledger.verification.rules.medication.MedicationUnitNormalizer;
import com.example.discharge.ledger.verification.rules.medication.MedicationUnitNormalizer.Dimension;
import com.example.discharge.ledger.verification.rules.medication.NormalizedQuantity;
import com.example.discharge.ledger.verification.rules.medication.NormalizedQuantity.Relation;
import com.example.discharge.ledger.verification.rules.medication.Parsed;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Synthetic strings only. */
class MedicationQuantityAndUnitTest {

    // ------------------------------------------------------------------ MedicationQuantityParser

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "500 mg|500|mg", "500mg|500|mg", "  500   MG  |500|mg", "0.5 g|0.5|g", "10.25 ml|10.25|ml",
            "1000 mg.|1000|mg", "5.0 mg|5.0|mg", "007 mg|7|mg", "2 tablets|2|tablets", "5|5|"})
    void parsesOneExactNumberAndKeepsTheUnitText(String raw, String amount, String unit) {
        Parsed<MedicationQuantityParser.ParsedQuantity> p = MedicationQuantityParser.parse(raw);
        assertTrue(p.isOk(), raw + " -> " + p.reason());
        assertEquals(0, new BigDecimal(amount).compareTo(p.value().amount()));
        assertEquals(unit == null ? "" : unit, p.value().unitText());
    }

    @Test
    void numbersAreExactDecimalsNotDoubles() {
        BigDecimal a = MedicationQuantityParser.parse("0.1 mg").value().amount();
        assertEquals("0.1", a.toPlainString());
        assertEquals("0.30", MedicationQuantityParser.parse("0.30 mg").value().amount().toPlainString()); // scale kept
        assertEquals("123456789012345678.123456789", MedicationQuantityParser.parse("123456789012345678.123456789 mg")
                .value().amount().toPlainString());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1,5 mg|ambiguous_decimal_separator", "1,000 mg|ambiguous_decimal_separator",
            ".5 mg|missing_leading_zero", "-5 mg|negative_or_signed", "+5 mg|negative_or_signed",
            "5-10 mg|range_not_supported", "5 to 10 mg|range_not_supported", "5 \u2013 10 mg|range_not_supported",
            "5/325 mg|combination_or_fraction_not_supported", "1/2 tablet|combination_or_fraction_not_supported",
            "5 + 5 mg|combination_or_fraction_not_supported", "5 mg 10 mg|multiple_quantities",
            "take 5 mg|text_before_quantity", "mg|no_number", "five mg|no_number",
            "1.2.3 mg|malformed_number", "5. mg|malformed_number", "0 mg|zero_quantity", "0.00 mg|zero_quantity"})
    void unsupportedOrAmbiguousTextIsNotAssessedWithAReason(String raw, String reason) {
        Parsed<MedicationQuantityParser.ParsedQuantity> p = MedicationQuantityParser.parse(raw);
        assertFalse(p.isOk(), raw);
        assertEquals(reason, p.reason(), raw);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\u200B"})
    void emptyIsNotAssessed(String raw) {
        assertEquals("value_empty", MedicationQuantityParser.parse(raw).reason());
    }

    @Test
    void nonLatinLettersAreUnsupportedButTheMicroSignIsTolerated() {
        assertEquals("unsupported_language", MedicationQuantityParser.parse("\u0969\u0966\u0966 \u092E\u093F\u0917\u094D\u0930\u093E").reason()); // Devanagari
        assertEquals("unsupported_language", MedicationQuantityParser.parse("500 \u043C\u0433").reason()); // Cyrillic mg
        assertTrue(MedicationQuantityParser.parse("500 \u00B5g").isOk());
        assertEquals("\u03BCg", MedicationQuantityParser.parse("500 \u00B5g").value().unitText()); // NFKC to Greek mu
    }

    @Test
    void fullWidthDigitsAreNormalisedByNfkc() {
        Parsed<MedicationQuantityParser.ParsedQuantity> p = MedicationQuantityParser.parse("\uFF15\uFF10\uFF10 mg");
        assertTrue(p.isOk());
        assertEquals(0, new BigDecimal("500").compareTo(p.value().amount()));
    }

    // ------------------------------------------------------------------ MedicationUnitNormalizer.normalize

    @ParameterizedTest
    @CsvSource({"mg,MASS,mg", "MG,MASS,mg", "milligrams,MASS,mg", "g,MASS,g", "gram,MASS,g", "mcg,MASS,mcg",
            "microgram,MASS,mcg", "\u00B5g,MASS,mcg", "\u03BCg,MASS,mcg", "ml,VOLUME,ml", "mL,VOLUME,ml", "milliliters,VOLUME,ml",
            "l,VOLUME,l", "litre,VOLUME,l", "tab,TABLET,tablet", "tablets,TABLET,tablet", "caps,CAPSULE,capsule",
            "drops,DROP,drop", "puffs,PUFF,puff", "patch,PATCH,patch", "IU,INTERNATIONAL_UNIT,iu", "i.u.,INTERNATIONAL_UNIT,iu",
            "units,UNIT,unit", "mEq,MILLIEQUIVALENT,meq", "mmol,MILLIMOLE,mmol", "%,PERCENT,%"})
    void supportedUnits(String text, Dimension dimension, String canonical) {
        Parsed<MedicationUnitNormalizer.Unit> u = MedicationUnitNormalizer.normalize(text);
        assertTrue(u.isOk(), text + " -> " + u.reason());
        assertEquals(dimension, u.value().dimension());
        assertEquals(canonical, u.value().canonical());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "|unit_missing", "u|ambiguous_unit_abbreviation", "U|ambiguous_unit_abbreviation",
            "ug|ambiguous_unit_abbreviation", "cc|ambiguous_unit_abbreviation", "mc|ambiguous_unit_abbreviation",
            "mg/kg|unsupported_compound_unit", "mg/ml|unsupported_compound_unit", "mg/5ml|unsupported_compound_unit",
            "kg|unsupported_unit", "oz|unsupported_unit", "spoonful|unsupported_unit", "mg twice daily|unsupported_unit",
            "\u043C\u0433|unsupported_language"})
    void unsupportedAmbiguousAndMissingUnits(String text, String reason) {
        assertEquals(reason, MedicationUnitNormalizer.normalize(text).reason());
    }

    // ------------------------------------------------------------------ equivalence and mismatch (exact)

    private static NormalizedQuantity q(String s) {
        Parsed<NormalizedQuantity> p = MedicationUnitNormalizer.normalizeQuantity(s);
        assertTrue(p.isOk(), s + " -> " + p.reason());
        return p.value();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "500 mg|500 mg|IDENTICAL", "500 mg|500 MG|IDENTICAL", "1.0 mg|1 mg|IDENTICAL", "1 tab|1 tablet|IDENTICAL",
            "1 g|1000 mg|EQUIVALENT_AFTER_CONVERSION", "0.5 g|500 mg|EQUIVALENT_AFTER_CONVERSION",
            "500 mcg|0.5 mg|EQUIVALENT_AFTER_CONVERSION", "0.001 g|1 mg|EQUIVALENT_AFTER_CONVERSION",
            "1 g|1000000 mcg|EQUIVALENT_AFTER_CONVERSION", "1 l|1000 ml|EQUIVALENT_AFTER_CONVERSION",
            "0.1 mg|100 mcg|EQUIVALENT_AFTER_CONVERSION"})
    void equalQuantities(String a, String b, Relation expected) {
        assertEquals(expected, NormalizedQuantity.compare(q(a), q(b)).relation());
        assertEquals(expected, NormalizedQuantity.compare(q(b), q(a)).relation());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "250 mg|500 mg", "5 mg|0.5 mg", "5 mg|25 mg", "25 mg|250 mg", "125 mg|1250 mg", "1 g|999 mg", "1 g|1001 mg",
            "0.5 g|50 mg", "500 mcg|5 mg", "1 l|100 ml", "0.3 mg|0.30001 mg", "1 tab|2 tablets"})
    void unequalQuantities(String a, String b) {
        assertEquals(Relation.DIFFERENT, NormalizedQuantity.compare(q(a), q(b)).relation());
        assertEquals(Relation.DIFFERENT, NormalizedQuantity.compare(q(b), q(a)).relation());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "5 mg|5 ml", "100 units|1 mg", "100 iu|100 units", "1 tab|1 capsule", "10 ml|10 drops", "5 %|5 mg",
            "1 mmol|1 meq"})
    void differentDimensionsAreNeverConverted(String a, String b) {
        NormalizedQuantity.Comparison c = NormalizedQuantity.compare(q(a), q(b));
        assertEquals(Relation.NOT_COMPARABLE, c.relation());
        assertEquals("unsupported_conversion", c.reason());
    }

    @Test
    void conversionIsExactForTinyAndHugeValues() {
        // 0.1 + 0.2 style floating point traps do not exist: everything is BigDecimal
        assertEquals(Relation.EQUIVALENT_AFTER_CONVERSION,
                NormalizedQuantity.compare(q("0.0003 g"), q("300 mcg")).relation());
        assertEquals(Relation.DIFFERENT, NormalizedQuantity.compare(q("0.0003 g"), q("300.000001 mcg")).relation());
        assertEquals("0.300", q("300 mcg").baseAmount().toPlainString());
        assertEquals("500", q("0.5 g").baseAmount().stripTrailingZeros().toPlainString());
    }

    @Test
    void normalizeQuantityPropagatesTheFailureReason() {
        assertEquals("unit_missing", MedicationUnitNormalizer.normalizeQuantity("500").reason());
        assertEquals("unsupported_unit", MedicationUnitNormalizer.normalizeQuantity("500 kg").reason());
        assertEquals("range_not_supported", MedicationUnitNormalizer.normalizeQuantity("5-10 mg").reason());
        assertEquals("ambiguous_unit_abbreviation", MedicationUnitNormalizer.normalizeQuantity("5 U").reason());
        assertEquals("unsupported_compound_unit", MedicationUnitNormalizer.normalizeQuantity("5 mg/kg").reason());
    }

    @Test
    void canonicalTextForDetails() {
        assertEquals("0.5 g", q("0.5 grams").canonical());
    }
}
