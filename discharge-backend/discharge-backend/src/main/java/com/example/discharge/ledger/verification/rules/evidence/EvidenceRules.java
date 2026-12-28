package com.example.discharge.ledger.verification.rules.evidence;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.VerificationRule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The evidence verification rules E01-E07 (Module 2B). Severities are PROVISIONAL review priorities and not
 * clinical risk assessments. See docs/module2b-evidence-verification.md for the full specification.
 */
public final class EvidenceRules {

    public static final String RULESET_VERSION = "evidence-2B.1";

    private EvidenceRules() {}

    public static RuleSet ruleSet(EvidenceRuleConfig config) {
        List<VerificationRule> rules = List.of(new E01(), new E02(), new E03(), new E04(), new E05(), new E06(), new E07());
        return new RuleSet(RULESET_VERSION, rules, config.toMap());
    }

    private static String where(EvidenceSnapshot ev) {
        return ev.documentId() + "#" + ev.pageNo();
    }

    // ------------------------------------------------------------------------------------------ E01

    /** E01: the fact must carry usable evidence: text, a page reference and offsets. */
    static final class E01 extends EvidenceRule {
        E01() { super("E01", "Evidence is present: non-empty text, page reference and valid offsets"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            EvidenceSnapshot ev = f.evidence();
            String code = null;
            if (loc.kind() == EvidenceLocation.Kind.NO_TEXT) code = "evidence_text_missing";
            else if (ev.documentId().isBlank()) code = "page_reference_missing";
            else if (!ev.located()) code = "offsets_missing";
            else if (ev.end() <= ev.start()) code = "offsets_invalid";
            if (code == null) return pass(null);
            return finding(code, FindingType.EVIDENCE_MISSING, FindingSeverity.HIGH, "evidence.missing",
                    Map.of("problem", code, "factType", f.factType().name()),
                    details("problem", code, "evidenceLength", Integer.toString(ev.text().length())));
        }
    }

    // ------------------------------------------------------------------------------------------ E02

    /** E02: the evidence really is at the stated place of the immutable source page. */
    static final class E02 extends EvidenceRule {
        E02() { super("E02", "Evidence is found in the source page at the stated location (recomputed, not trusted)"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            if (loc.kind() == EvidenceLocation.Kind.NO_TEXT) return notAssessed("evidence_missing");
            EvidenceSnapshot ev = f.evidence();
            if (loc.kind() == EvidenceLocation.Kind.NO_PAGE) {
                return found("page_not_found", ev, "page_not_found", f, loc);
            }
            List<String> problems = new ArrayList<>();
            if (loc.pageHashMismatch()) problems.add("page_hash_mismatch");
            switch (loc.kind()) {
                case OFFSETS_OUT_OF_RANGE -> problems.add("offsets_out_of_range");
                case TEXT_ELSEWHERE -> problems.add("offsets_do_not_match_text");
                case NOT_FOUND -> problems.add("text_not_on_page");
                case NORMALIZED_ELSEWHERE -> problems.add("offsets_do_not_match_text");
                default -> { }
            }
            if (problems.isEmpty()) return pass(loc.kind().name());
            String code = String.join(",", problems);
            return found(code, ev, code, f, loc);
        }

        private static Assessment found(String code, EvidenceSnapshot ev, String problems, FactSnapshot f, EvidenceLocation loc) {
            return finding(code, FindingType.EVIDENCE_NOT_IN_SOURCE, FindingSeverity.HIGH, "evidence.not_in_source",
                    Map.of("problems", problems, "location", where(ev)),
                    details("problems", problems, "locationKind", loc.kind().name(),
                            "storedStart", ev.start() == null ? null : ev.start().toString(),
                            "storedEnd", ev.end() == null ? null : ev.end().toString(),
                            "recordedPageHash", ev.pageContentHash()));
        }
    }

    // ------------------------------------------------------------------------------------------ E03

    /** E03: the (uncorrected) value is stated by the evidence, on token boundaries (500 mg is not in 1500 mg). */
    static final class E03 extends EvidenceRule {
        E03() { super("E03", "The extracted value is textually supported by the evidence (token-boundary match)"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            if (f.corrected()) return notApplicable("value_corrected_see_E05");
            var blocked = valueCheckPrerequisites(page, loc);
            if (blocked.isPresent()) return blocked.get();
            ValueMatcher.Match m = ValueMatcher.supports(f.currentValue(), f.evidence().text());
            return switch (m.status()) {
                case SUPPORTED -> pass(m.reason());
                case NOT_ASSESSED -> notAssessed(m.reason());
                case NOT_SUPPORTED -> finding(m.reason(), FindingType.VALUE_NOT_SUPPORTED, FindingSeverity.HIGH,
                        "evidence.value_not_supported",
                        Map.of("value", f.currentValue(), "factType", f.factType().name()),
                        details("matchMode", m.reason(), "value", f.currentValue()));
            };
        }
    }

    // ------------------------------------------------------------------------------------------ E04

    /** E04: the fact asserts the same polarity (affirmed/negated) as the evidence. English only. */
    static final class E04 extends EvidenceRule {
        E04() { super("E04", "The fact's assertion (affirmed/negated) matches the evidence (English negation scope)"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            var blocked = valueCheckPrerequisites(page, loc);
            if (blocked.isPresent()) return blocked.get();
            if (ValueMatcher.hasNonLatinLetter(f.currentValue())) return notAssessed("unsupported_language");
            NegationScope.Result r = NegationScope.assess(f.currentValue(), f.evidence().text(), cfg.negationWindowTokens());
            return switch (r.status()) {
                case MATCH -> pass(r.valueNegated() ? "both_negated" : "both_affirmed");
                case NOT_ASSESSED -> notAssessed(r.reason());
                case MISMATCH -> finding("polarity_mismatch", FindingType.ASSERTION_MISMATCH,
                        f.factType() == FactType.ALLERGY ? FindingSeverity.CRITICAL : FindingSeverity.HIGH,
                        "evidence.assertion_mismatch",
                        Map.of("value", f.currentValue(), "factType", f.factType().name()),
                        details("valueNegated", Boolean.toString(r.valueNegated()),
                                "evidenceNegated", Boolean.toString(r.evidenceNegated())));
            };
        }
    }

    // ------------------------------------------------------------------------------------------ E05

    /** E05: a clinician-corrected value is re-checked against the original evidence. Never rejects the correction. */
    static final class E05 extends EvidenceRule {
        E05() { super("E05", "A corrected value is rechecked against the original evidence (informational for review)"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            if (!f.corrected()) return notApplicable("not_corrected");
            var blocked = valueCheckPrerequisites(page, loc);
            if (blocked.isPresent()) return blocked.get();
            ValueMatcher.Match m = ValueMatcher.supports(f.currentValue(), f.evidence().text());
            return switch (m.status()) {
                case SUPPORTED -> pass(m.reason());
                case NOT_ASSESSED -> notAssessed(m.reason());
                case NOT_SUPPORTED -> finding(m.reason(), FindingType.CORRECTION_UNSUPPORTED, FindingSeverity.MEDIUM,
                        "evidence.correction_unsupported",
                        Map.of("extracted", f.extractedValue(), "corrected", f.currentValue()),
                        details("matchMode", m.reason(), "extractedValue", f.extractedValue(),
                                "correctedValue", f.currentValue(),
                                "note", "a clinician may know more than the quoted text; this does not reject the correction"));
            };
        }
    }

    // ------------------------------------------------------------------------------------------ E06

    /** E06: the quoted evidence occurs more than once on the page, so its location is ambiguous. */
    static final class E06 extends EvidenceRule {
        E06() { super("E06", "The evidence quote occurs only once on its page (otherwise the location is ambiguous)"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            if (loc.kind() == EvidenceLocation.Kind.NO_TEXT) return notAssessed("evidence_missing");
            if (loc.kind() == EvidenceLocation.Kind.NO_PAGE) return notAssessed("source_page_missing");
            int n = loc.exactOccurrences().size();
            if (n == 0) return notAssessed(loc.textExists() ? "exact_match_unavailable" : "evidence_not_in_source");
            if (n == 1) return pass("single_occurrence");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(n, cfg.maxReportedOccurrences()); i++) {
                if (i > 0) sb.append(';');
                sb.append(loc.exactOccurrences().get(i)[0]).append('-').append(loc.exactOccurrences().get(i)[1]);
            }
            EvidenceSnapshot ev = f.evidence();
            return finding("multiple_occurrences", FindingType.EVIDENCE_AMBIGUOUS, FindingSeverity.MEDIUM,
                    "evidence.ambiguous", Map.of("occurrences", Integer.toString(n), "location", where(ev)),
                    details("occurrenceCount", Integer.toString(n), "occurrences", sb.toString(),
                            "occurrencesTruncated", Boolean.toString(n > cfg.maxReportedOccurrences()),
                            "storedStart", ev.start() == null ? null : ev.start().toString(),
                            "storedEnd", ev.end() == null ? null : ev.end().toString()));
        }
    }

    // ------------------------------------------------------------------------------------------ E07

    /** E07: documented weak-grounding indicators (low OCR confidence, normalised match, near length limit, ...). */
    static final class E07 extends EvidenceRule {
        E07() { super("E07", "Weak-grounding indicators: low OCR confidence, normalised match, near length limit, very short evidence"); }

        @Override
        protected Assessment assess(FactSnapshot f, SourcePageSnapshot page, EvidenceLocation loc, EvidenceRuleConfig cfg) {
            if (loc.kind() == EvidenceLocation.Kind.NO_TEXT) return notAssessed("evidence_missing");
            List<String> indicators = new ArrayList<>();
            Double ocr = f.ocrConfidence();
            if (ocr != null && ocr < cfg.minOcrConfidence()) indicators.add("low_ocr_confidence");
            if (loc.kind() == EvidenceLocation.Kind.NORMALIZED_AT_OFFSETS
                    || loc.kind() == EvidenceLocation.Kind.NORMALIZED_ELSEWHERE) indicators.add("normalized_grounding");
            int len = f.evidence().text().length();
            if (len >= cfg.nearLengthRatio() * cfg.evidenceMaxLength()) indicators.add("near_length_limit");
            if (len < cfg.minEvidenceLength()) indicators.add("very_short_evidence");
            if (!indicators.isEmpty()) {
                String code = String.join(",", indicators);
                return finding(code, FindingType.WEAK_GROUNDING, FindingSeverity.LOW, "evidence.weak_grounding",
                        Map.of("indicators", code),
                        details("indicators", code, "ocrConfidence", ocr == null ? null : ocr.toString(),
                                "minOcrConfidence", Double.toString(cfg.minOcrConfidence()),
                                "evidenceLength", Integer.toString(len)));
            }
            if (ocr == null) return notAssessed("ocr_confidence_unknown");
            return pass(null);
        }
    }
}
