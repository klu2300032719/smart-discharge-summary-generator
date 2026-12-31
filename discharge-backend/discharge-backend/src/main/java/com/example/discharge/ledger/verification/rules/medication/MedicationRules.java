package com.example.discharge.ledger.verification.rules.medication;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.RuleOutcomeStatus;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleContext;
import com.example.discharge.ledger.verification.rules.RuleResult;
import com.example.discharge.ledger.verification.rules.VerificationRule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.TreeMap;

/**
 * Medication consistency rules (Module 2C). They compare the RECORDED (current) values of medication facts of one
 * case, as text. They never decide which value is right or newer, never convert across dimensions, never correct a
 * fact, and a finding is a prompt for human review, not a clinical statement. Severities are provisional review
 * priorities. M08 (unextracted candidates) is intentionally not part of this release.
 *
 *  M01 MEDICATION_NAME_VARIANT   same name key (NFKC/case/whitespace only), different written form   INFO
 *  M02 DOSE_MISMATCH             both doses supported, exactly comparable, and unequal               HIGH
 *  M03 FREQUENCY_MISMATCH        both frequencies supported, administration rates unequal             MEDIUM
 *  M04 DURATION_MISMATCH         both durations supported, comparable and unequal                     MEDIUM
 *  M05 UNIT_ISSUE                equal dose written in different units (1 g and 1000 mg)              INFO
 *  M06 ROUTE_MISMATCH            both routes recognised and different                                 HIGH
 *  M07 INCOMPLETE_MEDICATION_ENTRY  a required field missing, any field duplicated, or no group id      LOW (review)
 *  M09 DUPLICATE_ENTRY           two entries with the same name and equal recorded attributes         LOW (review)
 *
 * Every rule gives exactly one outcome per fact. REJECTED facts get NOT_APPLICABLE ("fact_rejected") and never take
 * part in a comparison. Pair rules aggregate per entry: FINDING, else NOT_ASSESSED, else PASS, else NOT_APPLICABLE.
 */
public final class MedicationRules {

    private static final String NOTE = "Text-level comparison of recorded values; not a clinical assessment";

    private MedicationRules() {}

    public static List<VerificationRule> rules() {
        return List.of(new M01(), new M02(), new M03(), new M04(), new M05(), new M06(), new M07(), new M09());
    }

    // ================================================================================== shared machinery

    private record Spec(FindingType type, FindingSeverity severity, String template, Map<String, String> details,
                        boolean reviewRequired) {}

    /** Result of comparing two entries for one rule. */
    private record PairOutcome(RuleOutcomeStatus status, String reason, Spec finding) {
        static PairOutcome pass(String reason) { return new PairOutcome(RuleOutcomeStatus.PASS, reason, null); }
        static PairOutcome notApplicable(String reason) { return new PairOutcome(RuleOutcomeStatus.NOT_APPLICABLE, reason, null); }
        static PairOutcome notAssessed(String reason) { return new PairOutcome(RuleOutcomeStatus.NOT_ASSESSED, reason, null); }
        static PairOutcome finding(String reason, Spec spec) { return new PairOutcome(RuleOutcomeStatus.FINDING, reason, spec); }
    }

    private static int rank(RuleOutcomeStatus s) {
        return switch (s) {
            case FINDING -> 3;
            case NOT_ASSESSED -> 2;
            case PASS -> 1;
            case NOT_APPLICABLE -> 0;
        };
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new TreeMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static Spec spec(FindingType type, FindingSeverity severity, String template, Map<String, String> details) {
        return new Spec(type, severity, template, details, severity.requiresReview());
    }

    /** Fixed facts of an outcome that do not depend on the rule's comparison. null if the rule must decide. */
    private static RuleOutcome commonOutcome(String id, String version, FactSnapshot f, MedicationView v) {
        if (!f.factType().isMedicationField()) return na(id, version, f, "not_a_medication_fact");
        if (f.status() == FactStatus.REJECTED) return na(id, version, f, "fact_rejected");
        return null;
    }

    private static RuleOutcome na(String id, String version, FactSnapshot f, String reason) {
        return new RuleOutcome(id, version, f.factId(), RuleOutcomeStatus.NOT_APPLICABLE, reason);
    }

    private static RuleOutcome out(String id, String version, FactSnapshot f, RuleOutcomeStatus s, String reason) {
        return new RuleOutcome(id, version, f.factId(), s, reason);
    }

    // ---- pair rules (M01-M06, M09): one carrier fact type, compared between the entries of a name bucket

    private abstract static class PairRule implements VerificationRule {
        private final String id;
        private final String description;
        private final FactType carrier;

        PairRule(String id, String description, FactType carrier) {
            this.id = id;
            this.description = description;
            this.carrier = carrier;
        }

        @Override public final String id() { return id; }
        @Override public String version() { return "1"; }
        @Override public final String description() { return description; }

        abstract PairOutcome assess(MedicationEntry a, MedicationEntry b);

        /**
         * Every fact the outcome for this pair was computed from. Default: the name facts (they decide which entries
         * are paired) and the compared attribute facts of both entries. M09 widens this to the whole entries.
         */
        Set<String> dependencies(MedicationEntry a, MedicationEntry b) {
            Set<String> ids = new TreeSet<>();
            for (MedicationEntry e : List.of(a, b)) {
                e.factsOf(FactType.MEDICATION_NAME).forEach(f -> ids.add(f.factId()));
                e.factsOf(carrier).forEach(f -> ids.add(f.factId()));
            }
            return ids;
        }

        @Override
        public final RuleResult evaluate(RuleContext context) {
            MedicationView v = new MedicationView(context.facts());
            Map<String, PairOutcome> best = new HashMap<>(); // groupId -> aggregated outcome
            List<RawFinding> findings = new ArrayList<>();
            for (MedicationView.Pair p : v.pairs) {
                PairOutcome o = assess(p.a(), p.b());
                best.merge(p.a().groupId(), o, PairRule::stronger);
                best.merge(p.b().groupId(), o, PairRule::stronger);
                if (o.finding() != null) {
                    FactSnapshot pf = p.a().single(carrier).orElseThrow();
                    FactSnapshot cf = p.b().single(carrier).orElseThrow();
                    Spec s = o.finding();
                    Map<String, String> details = standardDetails(pf, cf, p, s.details());
                    Map<String, String> params = map("primary.value", pf.currentValue(), "comparison.value", cf.currentValue());
                    findings.add(new RawFinding(id, version(), s.type(), s.severity(), pf, cf, pf.evidence(), cf.evidence(),
                            s.template(), params, details, s.reviewRequired(), dependencies(p.a(), p.b())));
                }
            }

            List<RuleOutcome> outcomes = new ArrayList<>();
            for (FactSnapshot f : context.facts()) {
                RuleOutcome common = commonOutcome(id, version(), f, v);
                if (common != null) { outcomes.add(common); continue; }
                if (v.unassignedReason.containsKey(f.factId())) {
                    outcomes.add(out(id, version(), f, RuleOutcomeStatus.NOT_ASSESSED, v.unassignedReason.get(f.factId())));
                    continue;
                }
                if (f.factType() != carrier) { outcomes.add(na(id, version(), f, "not_applicable_field")); continue; }
                MedicationEntry e = v.entryOfFact.get(f.factId());
                String badName = v.invalidNameReason.get(e.groupId());
                if (badName != null) {
                    outcomes.add(out(id, version(), f, RuleOutcomeStatus.NOT_ASSESSED, badName));
                    continue;
                }
                PairOutcome o = best.get(e.groupId());
                outcomes.add(o == null ? na(id, version(), f, "no_comparison_entry")
                        : out(id, version(), f, o.status(), o.reason()));
            }
            return new RuleResult(findings, outcomes);
        }

        private static PairOutcome stronger(PairOutcome x, PairOutcome y) {
            int c = Integer.compare(rank(x.status()), rank(y.status()));
            if (c != 0) return c > 0 ? x : y;
            return Comparator.nullsFirst(Comparator.<String>naturalOrder()).compare(x.reason(), y.reason()) <= 0 ? x : y;
        }

        private Map<String, String> standardDetails(FactSnapshot pf, FactSnapshot cf, MedicationView.Pair p,
                                                    Map<String, String> specific) {
            Map<String, String> d = map("primary.groupId", p.a().groupId(), "comparison.groupId", p.b().groupId(),
                    "primary.value", pf.currentValue(), "comparison.value", cf.currentValue(),
                    "primary.extractedValue", pf.extractedValue(), "comparison.extractedValue", cf.extractedValue(),
                    "chronology", "not_inferred", "note", NOTE);
            d.putAll(specific);
            return d;
        }
    }

    private static PairOutcome firstFailure(Parsed<?> a, Parsed<?> b) {
        if (!a.isOk()) return PairOutcome.notAssessed(a.reason());
        if (!b.isOk()) return PairOutcome.notAssessed(b.reason());
        return null;
    }

    // ================================================================================== M01

    static final class M01 extends PairRule {
        M01() { super("M01", "Same medication name key written in a different form (case, spacing, Unicode only)", FactType.MEDICATION_NAME); }

        @Override
        PairOutcome assess(MedicationEntry a, MedicationEntry b) {
            String va = a.single(FactType.MEDICATION_NAME).orElseThrow().currentValue();
            String vb = b.single(FactType.MEDICATION_NAME).orElseThrow().currentValue();
            if (va.equals(vb)) return PairOutcome.pass("identical_text");
            return PairOutcome.finding("formatting_variant", spec(FindingType.MEDICATION_NAME_VARIANT, FindingSeverity.INFO,
                    "medication.m01.name_variant", map("key", a.normalizedName().value(),
                            "limitation", "only case, whitespace and Unicode forms are folded; no brand/generic or spelling equivalence is claimed")));
        }
    }

    // ================================================================================== M02 / M05

    private static PairOutcome doseOutcome(MedicationEntry a, MedicationEntry b, boolean unitRule) {
        Parsed<NormalizedQuantity> da = a.dose();
        Parsed<NormalizedQuantity> db = b.dose();
        PairOutcome fail = firstFailure(da, db);
        if (fail != null) return fail;
        NormalizedQuantity.Comparison c = NormalizedQuantity.compare(da.value(), db.value());
        Map<String, String> d = map("primary.normalized", da.value().canonical(), "comparison.normalized", db.value().canonical(),
                "relation", c.relation().name());
        return switch (c.relation()) {
            case NOT_COMPARABLE -> PairOutcome.notAssessed(c.reason());
            case DIFFERENT -> unitRule ? PairOutcome.notApplicable("doses_differ")
                    : PairOutcome.finding("dose_differs", spec(FindingType.DOSE_MISMATCH, FindingSeverity.HIGH,
                            "medication.m02.dose_mismatch", d));
            case IDENTICAL -> unitRule ? PairOutcome.pass("same_unit") : PairOutcome.pass("equal_dose");
            case EQUIVALENT_AFTER_CONVERSION -> unitRule
                    ? PairOutcome.finding("equivalent_units_differ", spec(FindingType.UNIT_ISSUE, FindingSeverity.INFO,
                            "medication.m05.unit_issue", d))
                    : PairOutcome.pass("equal_after_conversion");
        };
    }

    static final class M02 extends PairRule {
        M02() { super("M02", "Recorded doses differ (only when both are supported and exactly comparable)", FactType.DOSE); }
        @Override PairOutcome assess(MedicationEntry a, MedicationEntry b) { return doseOutcome(a, b, false); }
    }

    static final class M05 extends PairRule {
        M05() { super("M05", "Equal doses written in different units (exact conversion within mass or volume)", FactType.DOSE); }
        @Override PairOutcome assess(MedicationEntry a, MedicationEntry b) { return doseOutcome(a, b, true); }
    }

    // ================================================================================== M03

    static final class M03 extends PairRule {
        M03() { super("M03", "Recorded frequencies have different administration rates", FactType.FREQUENCY); }

        @Override
        PairOutcome assess(MedicationEntry a, MedicationEntry b) {
            var fa = a.frequency();
            var fb = b.frequency();
            PairOutcome fail = firstFailure(fa, fb);
            if (fail != null) return fail;
            var c = MedicationFrequencyNormalizer.compare(fa.value(), fb.value());
            return switch (c.relation()) {
                case NOT_COMPARABLE -> PairOutcome.notAssessed(c.reason());
                // equal administrations per period only; the dosing times (q8h versus tid) are NOT compared
                case SAME_RATE -> PairOutcome.pass("same_administration_rate_timing_not_compared");
                case DIFFERENT_RATE -> PairOutcome.finding("rate_differs", spec(FindingType.FREQUENCY_MISMATCH,
                        FindingSeverity.MEDIUM, "medication.m03.frequency_mismatch",
                        map("primary.rate", fa.value().canonical(), "comparison.rate", fb.value().canonical(),
                                "limitation", "compares administrations per period only; dosing times are not compared")));
            };
        }
    }

    // ================================================================================== M04

    static final class M04 extends PairRule {
        M04() { super("M04", "Recorded durations differ (calendar months/years are never compared with fixed day counts)", FactType.DURATION); }

        @Override
        PairOutcome assess(MedicationEntry a, MedicationEntry b) {
            var da = a.duration();
            var db = b.duration();
            PairOutcome fail = firstFailure(da, db);
            if (fail != null) return fail;
            var c = MedicationDurationNormalizer.compare(da.value(), db.value());
            return switch (c.relation()) {
                case NOT_COMPARABLE -> PairOutcome.notAssessed(c.reason());
                case SAME -> PairOutcome.pass("equal_duration");
                case DIFFERENT -> PairOutcome.finding("duration_differs", spec(FindingType.DURATION_MISMATCH,
                        FindingSeverity.MEDIUM, "medication.m04.duration_mismatch",
                        map("primary.normalized", da.value().canonical(), "comparison.normalized", db.value().canonical())));
            };
        }
    }

    // ================================================================================== M06

    static final class M06 extends PairRule {
        M06() { super("M06", "Recorded routes are both recognised and different", FactType.ROUTE); }

        @Override
        PairOutcome assess(MedicationEntry a, MedicationEntry b) {
            var ra = a.route();
            var rb = b.route();
            PairOutcome fail = firstFailure(ra, rb);
            if (fail != null) return fail;
            if (MedicationRouteNormalizer.compare(ra.value(), rb.value()).same()) return PairOutcome.pass("same_route");
            return PairOutcome.finding("route_differs", spec(FindingType.ROUTE_MISMATCH, FindingSeverity.HIGH,
                    "medication.m06.route_mismatch", map("primary.normalized", ra.value().name(),
                            "comparison.normalized", rb.value().name())));
        }
    }

    // ================================================================================== M09

    static final class M09 extends PairRule {
        M09() { super("M09", "Two entries with the same name key and equal recorded attributes (review candidate)", FactType.MEDICATION_NAME); }

        /** The decision rests on every attribute of both entries, so every fact of both entries is a dependency. */
        @Override
        Set<String> dependencies(MedicationEntry a, MedicationEntry b) {
            Set<String> ids = new TreeSet<>();
            a.allFacts().forEach(f -> ids.add(f.factId()));
            b.allFacts().forEach(f -> ids.add(f.factId()));
            return ids;
        }

        @Override
        PairOutcome assess(MedicationEntry a, MedicationEntry b) {
            boolean differs = false;
            String unassessable = null;
            int equal = 0;
            List<String> equalFields = new ArrayList<>();
            for (FactType t : List.of(FactType.DOSE, FactType.FREQUENCY, FactType.DURATION, FactType.ROUTE)) {
                Parsed<?> pa = attribute(a, t);
                Parsed<?> pb = attribute(b, t);
                boolean missA = !pa.isOk() && pa.reason().endsWith("_missing");
                boolean missB = !pb.isOk() && pb.reason().endsWith("_missing");
                if (missA && missB) continue;
                if (missA != missB) { differs = true; continue; }
                if (!pa.isOk() || !pb.isOk()) {
                    String r = !pa.isOk() ? pa.reason() : pb.reason();
                    if (unassessable == null || r.compareTo(unassessable) < 0) unassessable = r;
                    continue;
                }
                if (exactlyEqual(t, pa.value(), pb.value())) { equal++; equalFields.add(t.name()); } else differs = true;
            }
            if (differs) return PairOutcome.pass("entries_differ");
            if (unassessable != null) return PairOutcome.notAssessed(unassessable);
            if (equal == 0) return PairOutcome.notAssessed("no_attributes_to_compare");
            return new PairOutcome(RuleOutcomeStatus.FINDING, "equal_entries", new Spec(FindingType.DUPLICATE_ENTRY,
                    FindingSeverity.LOW, "medication.m09.duplicate_entry",
                    map("equalFields", String.join(",", equalFields),
                            "limitation", "repetition may be intentional (for example a repeated listing across documents); this is a review candidate, not proof of an error"),
                    true));
        }

        private static Parsed<?> attribute(MedicationEntry e, FactType t) {
            return switch (t) {
                case DOSE -> e.dose();
                case FREQUENCY -> e.frequency();
                case DURATION -> e.duration();
                default -> e.route();
            };
        }

        private static boolean exactlyEqual(FactType t, Object x, Object y) {
            return switch (t) {
                case DOSE -> NormalizedQuantity.compare((NormalizedQuantity) x, (NormalizedQuantity) y).relation()
                        == NormalizedQuantity.Relation.IDENTICAL;
                case FREQUENCY -> {
                    var c = MedicationFrequencyNormalizer.compare((MedicationFrequencyNormalizer.Frequency) x,
                            (MedicationFrequencyNormalizer.Frequency) y);
                    yield c.relation() == MedicationFrequencyNormalizer.Relation.SAME_RATE;
                }
                case DURATION -> MedicationDurationNormalizer.compare((MedicationDurationNormalizer.Duration) x,
                        (MedicationDurationNormalizer.Duration) y).relation() == MedicationDurationNormalizer.Relation.SAME;
                default -> Objects.equals(x, y);
            };
        }
    }

    // ================================================================================== M07

    /** M07 is entry-level: it reports on one fact of the entry (the name fact if unique, else the lowest fact id). */
    static final class M07 implements VerificationRule {
        @Override public String id() { return "M07"; }
        @Override public String version() { return "1"; }
        @Override public String description() { return "Medication entry has a required field missing, a duplicated field, or no group id"; }

        @Override
        public RuleResult evaluate(RuleContext context) {
            MedicationRuleConfig cfg = MedicationRuleConfig.from(context.parameters());
            MedicationView v = new MedicationView(context.facts());
            List<RawFinding> findings = new ArrayList<>();
            Map<String, RuleOutcome> byFact = new HashMap<>();

            for (MedicationEntry e : v.assembled.entries()) {
                List<String> issues = new ArrayList<>();
                for (FactType t : FactType.values()) {
                    if (!t.isMedicationField()) continue;
                    if (e.isDuplicated(t)) issues.add(label(t) + "_duplicate");
                    if (e.isMissing(t) && cfg.requiredFields().contains(t)) issues.add(label(t) + "_missing");
                }
                issues.sort(Comparator.naturalOrder());
                FactSnapshot primary = e.single(FactType.MEDICATION_NAME).orElse(e.allFacts().get(0));
                for (FactSnapshot f : e.allFacts()) {
                    if (issues.isEmpty()) byFact.put(f.factId(), out("M07", "1", f, RuleOutcomeStatus.PASS, "entry_complete"));
                    else if (f == primary) byFact.put(f.factId(), out("M07", "1", f, RuleOutcomeStatus.FINDING, "incomplete_entry"));
                    else byFact.put(f.factId(), na("M07", "1", f, "reported_on_primary_fact"));
                }
                if (!issues.isEmpty()) {
                    // missing/duplicate attributes are judged from ALL facts of the entry
                    Set<String> deps = new TreeSet<>();
                    e.allFacts().forEach(x -> deps.add(x.factId()));
                    findings.add(incomplete(primary, "medication.m07.incomplete_entry",
                            map("groupId", e.groupId(), "issues", String.join(",", issues), "chronology", "not_inferred",
                                    "note", NOTE, "limitation", "reported for review; nothing is filled in or corrected"), deps));
                }
            }
            for (FactSnapshot f : context.facts()) {
                String reason = v.unassignedReason.get(f.factId());
                if (reason != null) {
                    byFact.put(f.factId(), out("M07", "1", f, RuleOutcomeStatus.FINDING, reason));
                    findings.add(incomplete(f, "medication.m07.no_group_id",
                            map("issues", reason, "note", NOTE, "limitation", "the fact cannot be attached to a medication entry; it is never matched by guessing"), Set.of()));
                }
            }
            List<RuleOutcome> outcomes = new ArrayList<>();
            for (FactSnapshot f : context.facts()) {
                RuleOutcome o = commonOutcome("M07", "1", f, v);
                outcomes.add(o != null ? o : byFact.get(f.factId()));
            }
            return new RuleResult(findings, outcomes);
        }

        private static RawFinding incomplete(FactSnapshot primary, String template, Map<String, String> details,
                                             Set<String> dependencies) {
            return new RawFinding("M07", "1", FindingType.INCOMPLETE_MEDICATION_ENTRY, FindingSeverity.LOW, primary, null,
                    primary.evidence(), null, template, map("value", primary.currentValue()), details, true, dependencies);
        }

        private static String label(FactType t) {
            return switch (t) {
                case MEDICATION_NAME -> "name";
                case DOSE -> "dose";
                case FREQUENCY -> "frequency";
                case DURATION -> "duration";
                default -> "route";
            };
        }
    }
}
