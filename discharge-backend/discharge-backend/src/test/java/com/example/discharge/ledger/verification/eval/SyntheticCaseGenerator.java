package com.example.discharge.ledger.verification.eval;

import com.example.discharge.ledger.verification.eval.EvalCase.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Deterministic generator of synthetic verification cases: the same seed always produces identical cases.
 * Only synthetic text is produced (every page carries a banner). The scenarios are the initial research
 * fixtures; no detection rule exists yet, the "expected" block is the oracle for future rules.
 */
public final class SyntheticCaseGenerator {

    public static final String FORMAT_VERSION = "1.0";
    public static final String BANNER = "SYNTHETIC TEST DOCUMENT - NOT A REAL PATIENT";

    private static final List<String> DRUGS = List.of("Paracetamol", "Ibuprofen", "Metformin", "Atorvastatin", "Cetirizine", "Omeprazole");
    private static final List<String> FREQS = List.of("twice daily", "once daily", "three times daily");
    private static final List<String> DURATIONS = List.of("3 days", "5 days", "7 days");
    private static final List<Integer> CLEAN_DOSES = List.of(250, 500, 650);
    private static final List<Integer> TRAP_DOSES = List.of(250, 500);
    private static final List<int[]> DOSE_PAIRS = List.of(new int[] {500, 650}, new int[] {250, 500}, new int[] {500, 1000});
    private static final List<String[]> EQUIVALENT = List.of(new String[] {"0.25 g", "250 mg"},
            new String[] {"0.5 g", "500 mg"}, new String[] {"1 g", "1000 mg"});
    private static final List<String> ALLERGENS = List.of("penicillin", "latex", "peanut");

    private final long seed;

    public SyntheticCaseGenerator(long seed) {
        this.seed = seed;
    }

    public List<EvalCase> generate() {
        return List.of(cleanMedication(), substringTrap(), equivalentUnits(), negationDropped(), negationConflict(),
                conflictingDoses(), nonEnglish());
    }

    // ------------------------------------------------------------------ scenarios

    private EvalCase cleanMedication() {
        Random r = rnd(1);
        String drug = pick(r, DRUGS), freq = pick(r, FREQS), dur = pick(r, DURATIONS);
        int dose = pick(r, CLEAN_DOSES);
        String text = BANNER + "\nTab " + drug + " " + dose + " mg " + freq + " for " + dur + "\n";
        String med = "Tab " + drug + " " + dose + " mg";
        List<EvalFact> facts = List.of(
                fact("name", "MEDICATION_NAME", "g1", drug, "d1", 1, text, med),
                fact("dose", "DOSE", "g1", dose + " mg", "d1", 1, text, med),
                fact("freq", "FREQUENCY", "g1", freq, "d1", 1, text, freq),
                fact("dur", "DURATION", "g1", dur, "d1", 1, text, "for " + dur));
        return build("clean-medication", "CLEAN", "A fully supported medication entry: nothing should be reported.",
                List.of(doc("d1", "PRESCRIPTION", "eng", text)), facts,
                new Expected(true, List.of(), List.of(), supported(facts),
                        new Baseline(null, null), "Negative control: no finding of any type is expected."));
    }

    private EvalCase substringTrap() {
        Random r = rnd(2);
        String drug = pick(r, DRUGS);
        int dose = pick(r, TRAP_DOSES);
        String shown = "1" + dose;
        String text = BANNER + "\nTab " + drug + " " + shown + " mg twice daily\n";
        String ev = "Tab " + drug + " " + shown + " mg";
        List<EvalFact> facts = List.of(
                fact("name", "MEDICATION_NAME", "g1", drug, "d1", 1, text, "Tab " + drug),
                fact("dose", "DOSE", "g1", dose + " mg", "d1", 1, text, ev));
        return build("substring-trap-dose", "CORRUPTED",
                "The extracted dose (" + dose + " mg) is a substring of the cited text (" + shown + " mg) but is not what it says.",
                List.of(doc("d1", "PRESCRIPTION", "eng", text)), facts,
                new Expected(true,
                        List.of(new ExpectedFinding("E03", "VALUE_NOT_SUPPORTED", "HIGH", "dose", null, true)),
                        List.of(), List.of(new ExpectedFactState("name", "EXISTS", "TEXTUALLY_SUPPORTED"),
                                new ExpectedFactState("dose", "EXISTS", "UNSUPPORTED")),
                        new Baseline(null, null),
                        "Module 1 reports GROUNDED for the dose (weakness F1, kept unchanged as a baseline)."));
    }

    private EvalCase equivalentUnits() {
        Random r = rnd(3);
        String drug = pick(r, DRUGS), freq = pick(r, FREQS);
        String[] pair = pick(r, EQUIVALENT);
        String t1 = BANNER + "\nTab " + drug + " " + pair[0] + " " + freq + "\n";
        String t2 = BANNER + "\nTab " + drug + " " + pair[1] + " " + freq + "\n";
        List<EvalFact> facts = List.of(
                fact("name1", "MEDICATION_NAME", "g1", drug, "d1", 1, t1, "Tab " + drug),
                fact("dose1", "DOSE", "g1", pair[0], "d1", 1, t1, "Tab " + drug + " " + pair[0]),
                fact("name2", "MEDICATION_NAME", "g2", drug, "d2", 1, t2, "Tab " + drug),
                fact("dose2", "DOSE", "g2", pair[1], "d2", 1, t2, "Tab " + drug + " " + pair[1]));
        return build("equivalent-units", "NEGATIVE_CONTROL",
                "The same quantity written in different units (" + pair[0] + " and " + pair[1] + "): not a dose mismatch.",
                List.of(doc("d1", "PRESCRIPTION", "eng", t1), doc("d2", "DISCHARGE_NOTE", "eng", t2)), facts,
                new Expected(true,
                        List.of(new ExpectedFinding("M05", "UNIT_ISSUE", "INFO", "dose2", "dose1", false)),
                        List.of(new ForbiddenFinding("DOSE_MISMATCH", List.of("dose1", "dose2"),
                                "quantities are equal after unit normalisation")),
                        supported(facts), new Baseline(null, true),
                        "Module 1 flags the pair as a conflict because it compares strings (weakness F5, kept unchanged). "
                                + "No chronology between the two documents is assumed."));
    }

    private EvalCase negationDropped() {
        Random r = rnd(4);
        String allergen = pick(r, ALLERGENS);
        String text = BANNER + "\nAllergies: No " + allergen + " allergy\n";
        List<EvalFact> facts = List.of(
                fact("allergy", "ALLERGY", null, allergen + " allergy", "d1", 1, text, "No " + allergen + " allergy"));
        return build("negation-dropped", "CORRUPTED",
                "The cited text negates the allergy but the extracted value states it.",
                List.of(doc("d1", "DISCHARGE_NOTE", "eng", text)), facts,
                new Expected(true,
                        List.of(new ExpectedFinding("E04", "ASSERTION_MISMATCH", "CRITICAL", "allergy", null, true)),
                        List.of(), List.of(new ExpectedFactState("allergy", "EXISTS", "UNSUPPORTED")),
                        new Baseline(null, null),
                        "Module 1 reports GROUNDED because the value text occurs in the evidence (weakness F2, kept unchanged)."));
    }

    private EvalCase negationConflict() {
        Random r = rnd(5);
        String allergen = pick(r, ALLERGENS);
        String t1 = BANNER + "\nAllergies: " + allergen + " allergy\n";
        String t2 = BANNER + "\nAllergies: No " + allergen + " allergy\n";
        List<EvalFact> facts = List.of(
                fact("affirmed", "ALLERGY", null, allergen + " allergy", "d1", 1, t1, allergen + " allergy"),
                fact("negated", "ALLERGY", null, "No " + allergen + " allergy", "d2", 1, t2, "No " + allergen + " allergy"));
        return build("negation-conflict", "CORRUPTED",
                "Two documents state and deny the same allergy. Both are kept; neither is chosen.",
                List.of(doc("d1", "PRESCRIPTION", "eng", t1), doc("d2", "DISCHARGE_NOTE", "eng", t2)), facts,
                new Expected(true,
                        List.of(new ExpectedFinding("S01", "NEGATION_CONFLICT", "CRITICAL", "affirmed", "negated", true)),
                        List.of(new ForbiddenFinding("ASSERTION_MISMATCH", List.of("affirmed", "negated"),
                                "each value is faithfully stated by its own evidence")),
                        supported(facts), new Baseline(null, null),
                        "Document chronology is unknown and must not be inferred from upload order."));
    }

    private EvalCase conflictingDoses() {
        Random r = rnd(6);
        String drug = pick(r, DRUGS), freq = pick(r, FREQS);
        int[] pair = pick(r, DOSE_PAIRS);
        String t1 = BANNER + "\nTab " + drug + " " + pair[0] + " mg " + freq + "\n";
        String t2 = BANNER + "\nTab " + drug + " " + pair[1] + " mg " + freq + "\n";
        List<EvalFact> facts = List.of(
                fact("name1", "MEDICATION_NAME", "g1", drug, "d1", 1, t1, "Tab " + drug),
                fact("dose1", "DOSE", "g1", pair[0] + " mg", "d1", 1, t1, "Tab " + drug + " " + pair[0] + " mg"),
                fact("name2", "MEDICATION_NAME", "g2", drug, "d1", 2, t2, "Tab " + drug),
                fact("dose2", "DOSE", "g2", pair[1] + " mg", "d1", 2, t2, "Tab " + drug + " " + pair[1] + " mg"));
        return build("conflicting-doses", "CORRUPTED",
                "The same medication is stated with different doses on two pages. Both are preserved; neither is chosen.",
                List.of(new EvalDocument("d1", "PRESCRIPTION", "eng", List.of(new EvalPage(1, t1), new EvalPage(2, t2)))),
                facts,
                new Expected(true,
                        List.of(new ExpectedFinding("M02", "DOSE_MISMATCH", "HIGH", "dose1", "dose2", true)),
                        List.of(new ForbiddenFinding("UNIT_ISSUE", List.of("dose1", "dose2"), "same unit on both sides")),
                        supported(facts), new Baseline(null, true),
                        "A difference is a reason for review, not a claim that either dose is wrong or dangerous."));
    }

    private EvalCase nonEnglish() {
        String text = BANNER + "\n\u091F\u0948\u092C \u092A\u0948\u0930\u093E\u0938\u093F\u091F\u093E\u092E\u094B\u0932 500 mg \u0926\u093F\u0928 \u092E\u0947\u0902 \u0926\u094B \u092C\u093E\u0930\n";
        String name = "\u092A\u0948\u0930\u093E\u0938\u093F\u091F\u093E\u092E\u094B\u0932";
        String ev = "\u091F\u0948\u092C " + name + " 500 mg";
        List<EvalFact> facts = List.of(
                fact("name", "MEDICATION_NAME", "g1", name, "d1", 1, text, ev),
                fact("dose", "DOSE", "g1", "500 mg", "d1", 1, text, ev));
        return build("non-english-not-assessed", "NEGATIVE_CONTROL",
                "Hindi-script source text: language-specific rules do not exist yet, so nothing may be assessed or reported.",
                List.of(doc("d1", "PRESCRIPTION", "hin", text)), facts,
                new Expected(true, List.of(),
                        List.of(new ForbiddenFinding("VALUE_NOT_SUPPORTED", List.of("name", "dose"), "not assessed"),
                                new ForbiddenFinding("ASSERTION_MISMATCH", List.of("name", "dose"), "not assessed")),
                        List.of(new ExpectedFactState("name", "EXISTS", "NOT_ASSESSED"),
                                new ExpectedFactState("dose", "EXISTS", "NOT_ASSESSED")),
                        new Baseline(null, null),
                        "Non-English facts must be NOT_ASSESSED (never PASS) until language-specific rules exist."));
    }

    // ------------------------------------------------------------------ helpers

    private Random rnd(int scenarioIndex) {
        return new Random(seed * 1_000_003L + scenarioIndex);
    }

    private static <T> T pick(Random r, List<T> list) {
        return list.get(r.nextInt(list.size()));
    }

    private EvalCase build(String scenario, String category, String description, List<EvalDocument> docs,
                           List<EvalFact> facts, Expected expected) {
        Map<String, String> grounding = new TreeMap<>();
        for (EvalFact f : facts) {
            String pageText = docs.stream().filter(d -> d.documentId().equals(f.documentId())).findFirst().orElseThrow()
                    .pages().stream().filter(p -> p.pageNo() == f.pageNo()).findFirst().orElseThrow().text();
            grounding.put(f.key(), Baselines.grounding(pageText, f));
        }
        Expected withBaseline = new Expected(expected.severityProvisional(), expected.findings(), expected.mustNotReport(),
                expected.factStates(), new Baseline(grounding, expected.module1Baseline().conflictFlagged()), expected.notes());
        return new EvalCase(FORMAT_VERSION, "SYNTH-" + seed + "-" + scenario, seed, true, category, scenario,
                description, docs, facts, withBaseline);
    }

    private static EvalDocument doc(String id, String type, String language, String text) {
        return new EvalDocument(id, type, language, List.of(new EvalPage(1, text)));
    }

    private static EvalFact fact(String key, String type, String group, String value, String docId, int pageNo,
                                 String pageText, String evidence) {
        int start = pageText.indexOf(evidence);
        if (start < 0) throw new IllegalStateException("evidence not on page for fact " + key);
        return new EvalFact(key, type, group, value, value, "UNVERIFIED", "EXTRACTED", docId, pageNo, evidence,
                start, start + evidence.length());
    }

    private static List<ExpectedFactState> supported(List<EvalFact> facts) {
        List<ExpectedFactState> out = new ArrayList<>();
        for (EvalFact f : facts) out.add(new ExpectedFactState(f.key(), "EXISTS", "TEXTUALLY_SUPPORTED"));
        return out;
    }

}
