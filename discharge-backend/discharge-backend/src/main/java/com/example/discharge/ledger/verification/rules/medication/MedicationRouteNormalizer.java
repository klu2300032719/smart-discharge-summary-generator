package com.example.discharge.ledger.verification.rules.medication;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Maps a recorded route to a closed set of canonical routes through exact synonym tables (no fuzzy matching).
 *
 * NOT_ASSESSED reasons: value_empty, unsupported_language, multiple_routes (iv/im, "iv or po"),
 * ambiguous_abbreviation (sq, subq, od, os, ou, ad, as, au), unsupported_route.
 */
public final class MedicationRouteNormalizer {

    public enum Route {
        ORAL, INTRAVENOUS, INTRAMUSCULAR, SUBCUTANEOUS, TOPICAL, SUBLINGUAL, RECTAL, INHALED, OPHTHALMIC, OTIC, NASAL,
        TRANSDERMAL
    }

    public record Comparison(boolean same) {}

    /** Eye/ear laterality and injection-route abbreviations that are known sources of misreading. */
    private static final Set<String> AMBIGUOUS = Set.of("sq", "subq", "sub q", "sub-q", "od", "os", "ou", "ad", "as", "au");

    private static final Pattern MULTIPLE = Pattern.compile("[/,+&]|\\b(?:or|and)\\b");

    private static final Map<String, Route> SYNONYMS = build();

    private MedicationRouteNormalizer() {}

    private static Map<String, Route> build() {
        Map<String, Route> m = new HashMap<>();
        add(m, Route.ORAL, "po", "per os", "oral", "orally", "by mouth");
        add(m, Route.INTRAVENOUS, "iv", "intravenous", "intravenously");
        add(m, Route.INTRAMUSCULAR, "im", "intramuscular", "intramuscularly");
        add(m, Route.SUBCUTANEOUS, "sc", "subcut", "subcutaneous", "subcutaneously");
        add(m, Route.TOPICAL, "topical", "topically");
        add(m, Route.SUBLINGUAL, "sl", "sublingual", "sublingually");
        add(m, Route.RECTAL, "pr", "rectal", "rectally", "per rectum");
        add(m, Route.INHALED, "inhaled", "inhalation", "by inhalation", "inh");
        add(m, Route.OPHTHALMIC, "ophthalmic", "eye", "into the eye");
        add(m, Route.OTIC, "otic", "ear", "into the ear");
        add(m, Route.NASAL, "nasal", "intranasal", "intranasally");
        add(m, Route.TRANSDERMAL, "transdermal", "transdermally");
        return Map.copyOf(m);
    }

    private static void add(Map<String, Route> m, Route r, String... spellings) {
        for (String s : spellings) m.put(s, r);
    }

    public static Parsed<Route> normalize(String raw) {
        String s = MedicationText.clean(raw);
        if (s.isEmpty()) return Parsed.notAssessed(MedicationText.VALUE_EMPTY);
        if (MedicationText.hasNonLatinLetter(s)) return Parsed.notAssessed(MedicationText.UNSUPPORTED_LANGUAGE);
        s = s.replace(".", "").replaceAll("\\s+", " ").trim();
        if (AMBIGUOUS.contains(s)) return Parsed.notAssessed("ambiguous_abbreviation");
        if (MULTIPLE.matcher(s).find()) return Parsed.notAssessed("multiple_routes");
        Route r = SYNONYMS.get(s);
        return r == null ? Parsed.notAssessed("unsupported_route") : Parsed.ok(r);
    }

    public static Comparison compare(Route a, Route b) {
        return new Comparison(a == b);
    }
}
