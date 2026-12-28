package com.example.discharge.ledger.verification.rules.evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Research parameters of the evidence rules. They are carried as string parameters of the RuleSet, so they
 * are part of its configuration hash (a run is reproducible only together with its configuration).
 *
 * IMPORTANT: none of these numbers is a clinical threshold. They are uncalibrated research defaults that
 * control how cautious the engine is about the TEXT quality of the evidence; they must be tuned (and the
 * tuning reported) during the evaluation phase before any accuracy is claimed.
 *
 * @param evidenceMaxLength  Module 1 rejects evidence longer than this (GroundingVerifier.MAX_EVIDENCE_LENGTH)
 * @param nearLengthRatio    E07: evidence at least this fraction of the limit is "near the limit" (0..1]
 * @param minOcrConfidence   E07: OCR confidence (Tesseract scale 0-100) below this is "low"
 * @param minEvidenceLength  E07: evidence shorter than this many characters is "very short"
 * @param negationWindowTokens E04: how many tokens a negation cue may be away from the asserted text
 * @param maxReportedOccurrences E06: cap on the number of locations written into a finding
 * @param sentinels          E01: strings that mean "no evidence" (compared after trim and lower-casing)
 */
public record EvidenceRuleConfig(int evidenceMaxLength, double nearLengthRatio, double minOcrConfidence,
                                 int minEvidenceLength, int negationWindowTokens, int maxReportedOccurrences,
                                 List<String> sentinels) {

    public static final String EVIDENCE_MAX_LENGTH = "maxEvidenceLength";
    public static final String NEAR_LENGTH_RATIO = "e07.nearLengthRatio";
    public static final String MIN_OCR_CONFIDENCE = "e07.minOcrConfidence";
    public static final String MIN_EVIDENCE_LENGTH = "e07.minEvidenceLength";
    public static final String NEGATION_WINDOW = "e04.negationWindowTokens";
    public static final String MAX_OCCURRENCES = "e06.maxReportedOccurrences";
    public static final String SENTINELS = "e01.sentinels";

    public EvidenceRuleConfig {
        if (evidenceMaxLength < 1) throw new IllegalArgumentException(EVIDENCE_MAX_LENGTH + " must be >= 1");
        if (!(nearLengthRatio > 0 && nearLengthRatio <= 1)) throw new IllegalArgumentException(NEAR_LENGTH_RATIO + " must be in (0,1]");
        if (!(minOcrConfidence >= 0 && minOcrConfidence <= 100)) throw new IllegalArgumentException(MIN_OCR_CONFIDENCE + " must be in [0,100]");
        if (minEvidenceLength < 0) throw new IllegalArgumentException(MIN_EVIDENCE_LENGTH + " must be >= 0");
        if (negationWindowTokens < 1) throw new IllegalArgumentException(NEGATION_WINDOW + " must be >= 1");
        if (maxReportedOccurrences < 1) throw new IllegalArgumentException(MAX_OCCURRENCES + " must be >= 1");
        sentinels = List.copyOf(sentinels);
    }

    public static EvidenceRuleConfig defaults() {
        return from(Map.of());
    }

    /** Reads the parameters of a rule set; missing entries take the documented defaults. */
    public static EvidenceRuleConfig from(Map<String, String> p) {
        return new EvidenceRuleConfig(
                intParam(p, EVIDENCE_MAX_LENGTH, 300),
                doubleParam(p, NEAR_LENGTH_RATIO, 0.8),
                doubleParam(p, MIN_OCR_CONFIDENCE, 60.0),
                intParam(p, MIN_EVIDENCE_LENGTH, 3),
                intParam(p, NEGATION_WINDOW, 6),
                intParam(p, MAX_OCCURRENCES, 20),
                listParam(p.get(SENTINELS), "(none),(null),(empty),(missing),null,n/a,-,--,---"));
    }

    /** Sorted string form, used as the RuleSet parameters (and therefore in its configuration hash). */
    public Map<String, String> toMap() {
        Map<String, String> m = new TreeMap<>();
        m.put(EVIDENCE_MAX_LENGTH, Integer.toString(evidenceMaxLength));
        m.put(NEAR_LENGTH_RATIO, Double.toString(nearLengthRatio));
        m.put(MIN_OCR_CONFIDENCE, Double.toString(minOcrConfidence));
        m.put(MIN_EVIDENCE_LENGTH, Integer.toString(minEvidenceLength));
        m.put(NEGATION_WINDOW, Integer.toString(negationWindowTokens));
        m.put(MAX_OCCURRENCES, Integer.toString(maxReportedOccurrences));
        m.put(SENTINELS, String.join(",", sentinels));
        return m;
    }

    private static int intParam(Map<String, String> p, String key, int def) {
        String v = p.get(key);
        if (v == null || v.isBlank()) return def;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " is not an integer: " + v);
        }
    }

    private static double doubleParam(Map<String, String> p, String key, double def) {
        String v = p.get(key);
        if (v == null || v.isBlank()) return def;
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " is not a number: " + v);
        }
    }

    private static List<String> listParam(String raw, String def) {
        String v = raw == null || raw.isBlank() ? def : raw;
        List<String> out = new ArrayList<>();
        for (String s : v.split(",", -1)) {
            String t = s.strip().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}
