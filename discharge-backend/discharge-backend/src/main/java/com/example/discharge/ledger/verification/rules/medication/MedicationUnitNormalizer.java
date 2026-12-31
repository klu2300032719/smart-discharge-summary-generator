package com.example.discharge.ledger.verification.rules.medication;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * Maps unit text to a closed set of supported units. Exact conversion exists ONLY inside two dimensions:
 * mass (mcg, mg, g) and volume (mL, L). Every other unit is its own dimension and is never converted:
 * tablets are not capsules, international units are not "units", and nothing converts between mass and volume
 * (that would need a concentration). Weight-based or concentration units ("mg/kg", "mg/ml") are unsupported.
 *
 * NOT_ASSESSED reasons: unit_missing, unsupported_language, unsupported_compound_unit,
 * ambiguous_unit_abbreviation (u, ug, cc, mc), unsupported_unit.
 */
public final class MedicationUnitNormalizer {

    public enum Dimension {
        MASS, VOLUME, TABLET, CAPSULE, DROP, PUFF, PATCH, INTERNATIONAL_UNIT, UNIT, MILLIEQUIVALENT, MILLIMOLE, PERCENT
    }

    /** @param toBase exact factor to the dimension's base unit (mass: mg, volume: mL; 1 for all others) */
    public record Unit(Dimension dimension, String canonical, BigDecimal toBase) {}

    /** Abbreviations that are well known sources of misreading: never interpreted. */
    private static final Set<String> AMBIGUOUS = Set.of("u", "ug", "cc", "mc");

    private static final Map<String, Unit> UNITS = build();

    private MedicationUnitNormalizer() {}

    private static Map<String, Unit> build() {
        Map<String, Unit> m = new java.util.HashMap<>();
        Unit mcg = new Unit(Dimension.MASS, "mcg", new BigDecimal("0.001"));
        Unit mg = new Unit(Dimension.MASS, "mg", BigDecimal.ONE);
        Unit g = new Unit(Dimension.MASS, "g", new BigDecimal("1000"));
        for (String s : new String[] {"mcg", "\u03BCg", "microgram", "micrograms"}) m.put(s, mcg);
        for (String s : new String[] {"mg", "milligram", "milligrams"}) m.put(s, mg);
        for (String s : new String[] {"g", "gram", "grams"}) m.put(s, g);
        Unit ml = new Unit(Dimension.VOLUME, "ml", BigDecimal.ONE);
        Unit l = new Unit(Dimension.VOLUME, "l", new BigDecimal("1000"));
        for (String s : new String[] {"ml", "mls", "millilitre", "millilitres", "milliliter", "milliliters"}) m.put(s, ml);
        for (String s : new String[] {"l", "litre", "litres", "liter", "liters"}) m.put(s, l);
        put(m, Dimension.TABLET, "tablet", "tab", "tabs", "tablets");
        put(m, Dimension.CAPSULE, "capsule", "cap", "caps", "capsules");
        put(m, Dimension.DROP, "drop", "drops");
        put(m, Dimension.PUFF, "puff", "puffs");
        put(m, Dimension.PATCH, "patch", "patches");
        put(m, Dimension.INTERNATIONAL_UNIT, "iu", "international unit", "international units");
        put(m, Dimension.UNIT, "unit", "units");
        put(m, Dimension.MILLIEQUIVALENT, "meq");
        put(m, Dimension.MILLIMOLE, "mmol");
        put(m, Dimension.PERCENT, "%", "percent");
        return Map.copyOf(m);
    }

    private static void put(Map<String, Unit> m, Dimension d, String... spellings) {
        Unit unit = new Unit(d, spellings[0], BigDecimal.ONE);
        for (String s : spellings) m.put(s, unit);
    }

    public static Parsed<Unit> normalize(String unitText) {
        String t = MedicationText.clean(unitText).replace(".", "");
        if (t.isEmpty()) return Parsed.notAssessed("unit_missing");
        if (MedicationText.hasNonLatinLetter(t)) return Parsed.notAssessed(MedicationText.UNSUPPORTED_LANGUAGE);
        if (t.indexOf('/') >= 0) return Parsed.notAssessed("unsupported_compound_unit");
        if (AMBIGUOUS.contains(t)) return Parsed.notAssessed("ambiguous_unit_abbreviation");
        Unit u = UNITS.get(t);
        return u == null ? Parsed.notAssessed("unsupported_unit") : Parsed.ok(u);
    }

    /** Parses "500 mg" completely: number and unit. */
    public static Parsed<NormalizedQuantity> normalizeQuantity(String raw) {
        Parsed<MedicationQuantityParser.ParsedQuantity> q = MedicationQuantityParser.parse(raw);
        if (!q.isOk()) return q.failure();
        Parsed<Unit> u = normalize(q.value().unitText());
        if (!u.isOk()) return u.failure();
        return Parsed.ok(new NormalizedQuantity(q.value().amount(), u.value()));
    }
}
